package lk.saralanka.desktop.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Moves bill lines from SQLite to the hosted database.
 *
 * <p>A line is deleted from SQLite only after the server has confirmed it. Each line carries an upload key the
 * server remembers, so sending it again after a lost answer never saves it twice.
 */
public class BillTransfer {

    private static final Logger LOG = Logger.getLogger(BillTransfer.class.getName());

    private static final int LINES_PER_REQUEST = 100;
    private static final Duration FRESH_ITEMS = Duration.ofSeconds(30);
    private static final long RETRY_REFUSED_MILLIS = 5 * 60_000;
    private static final long CHECK_EVERY_MILLIS = 10_000;
    private static final long ANSWER_LATE_MILLIS = 8_000;
    /** The server remembers upload keys for a day. */
    private static final long KEY_KNOWN_MILLIS = 20 * 3_600_000L;
    /** Longer than the write timeout: a slow request may still finish on the server. */
    private static final long SETTLE_AFTER_MILLIS = 60_000;
    /** These answers say that nothing was saved. */
    private static final Set<Integer> NOTHING_SAVED = Set.of(400, 401, 403, 404, 405, 413, 419, 422, 429);

    private final LocalDb db;
    private final ServerClient server;
    private final ServerLists lists;
    private final SaleStore sales;
    private final Outbox outbox;
    private final DataLock lock;
    private final BackgroundJobs jobs;

    private final ReentrantLock moving = new ReentrantLock(true);
    private final AtomicBoolean syncWaiting = new AtomicBoolean();
    private long lastSync;
    private long lastSettle;

    public BillTransfer(LocalDb db, ServerClient server, ServerLists lists, SaleStore sales, Outbox outbox, DataLock lock, BackgroundJobs jobs) {
        this.db = db;
        this.server = server;
        this.lists = lists;
        this.sales = sales;
        this.outbox = outbox;
        this.lock = lock;
        this.jobs = jobs;
    }

    /** A SQLite line and its hosted record. */
    private static final class Pair {
        private final JsonObject row;
        private final JsonObject sale;

        Pair(JsonObject row, JsonObject sale) {
            this.row = row;
            this.sale = sale;
        }
    }

    /** One job at a time for everything that moves lines to the server. */
    public <T> T exclusive(Supplier<T> job) {
        lock.unlocked(() -> {
            moving.lock();
            return null;
        });
        try {
            return job.get();
        } finally {
            moving.unlock();
        }
    }

    // ------------------------------------------------------------------ small steps

    private JsonObject toUploadLine(JsonObject row) {
        // The server takes the bag weight off again, so it is added here
        double bags = lists.bagWeight(Json.text(row, "item_code")) * Json.integer(row, "packs");
        JsonObject line = Json.object("client_key", Json.text(row, "upload_key"), "weight", ServerLists.clean(Json.number(row, "weight") + bags),
            "pack_due", 0, "bill_no", null);
        for (String field : List.of("supplier_code", "customer_code", "customer_name", "item_code", "item_name", "price_per_kg", "total", "packs",
            "given_amount", "bill_printed")) {
            line.add(field, row.get(field));
        }
        return line;
    }

    private JsonArray toUploadLines(List<JsonObject> rows) {
        JsonArray lines = new JsonArray();
        rows.forEach(row -> lines.add(toUploadLine(row)));
        return lines;
    }

    private void markSent(List<JsonObject> rows, User user) {
        long lastHostedId = sales.hostedRows(user).keySet().stream().mapToLong(Long::longValue).max().orElse(0);
        db.transaction(() -> rows.forEach(row -> db.run(
            "UPDATE sales SET sent = 1, sent_at = ?, sent_after_id = coalesce(sent_after_id, ?), sent_by = ? WHERE id = ?",
            System.currentTimeMillis(), lastHostedId, user.getId(), Json.id(row))));
    }

    /**
     * The server certainly does not have these lines (any more).
     *
     * @param newKey true when the server knows the present key for a record that was deleted
     */
    private void markNotSent(Collection<JsonObject> rows, boolean newKey) {
        db.transaction(() -> rows.forEach(row -> db.run(
            "UPDATE sales SET sent = 0, sent_at = NULL, sent_after_id = NULL, sent_by = NULL, upload_key = ? WHERE id = ?",
            newKey ? UUID.randomUUID().toString() : Json.text(row, "upload_key"), Json.id(row))));
    }

    private static List<Pair> pair(List<JsonObject> rows, List<JsonObject> results) {
        Map<String, JsonObject> byKey = new HashMap<>();
        rows.forEach(row -> byKey.put(Json.text(row, "upload_key"), row));
        List<Pair> pairs = new ArrayList<>();
        for (JsonObject result : results) {
            JsonObject row = byKey.get(Json.text(result, "client_key"));
            JsonObject sale = Json.child(result, "sale");
            if (Json.isTrue(result, "ok") && row != null && sale != null) {
                pairs.add(new Pair(row, sale));
            }
        }
        return pairs;
    }

    private static boolean sameLine(JsonObject a, JsonObject b) {
        for (String field : List.of("customer_code", "supplier_code", "item_code")) {
            if (!Json.code(a, field).equals(Json.code(b, field))) {
                return false;
            }
        }
        return Math.abs(Json.number(a, "weight") - Json.number(b, "weight")) < 0.001
            && Math.abs(Json.number(a, "price_per_kg") - Json.number(b, "price_per_kg")) < 0.006
            && Json.integer(a, "packs") == Json.integer(b, "packs");
    }

    private static Set<Long> saleIds(List<Pair> pairs) {
        return pairs.stream().map(pair -> Json.id(pair.sale)).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** The server has these lines: remove them from SQLite. */
    private void finishMove(List<Pair> pairs, JsonObject printed, User user) {
        if (pairs.isEmpty()) {
            return;
        }
        Map<Long, JsonObject> known = new LinkedHashMap<>(sales.hostedRows(user));
        pairs.forEach(pair -> known.put(Json.id(pair.sale), Json.merge(pair.sale.deepCopy(), printed)));
        sales.setHostedRows(user, known.values());
        db.transaction(() -> pairs.forEach(pair -> removeMovedLine(pair.row, pair.sale)));
        outbox.sendInBackground(user.getToken());
    }

    private void removeMovedLine(JsonObject row, JsonObject sale) {
        long saleId = Json.id(sale);
        JsonObject now = sales.row(Json.id(row));
        sales.removeMoved(row, saleId);
        if (now != null && !sameLine(now, row)) { // edited here while it was on its way
            outbox.add("PUT", "/sales/" + saleId, SaleStore.toEdit(now, null), List.of(saleId));
        }
        // The credit figures are not part of a new line on the server, so they follow separately
        if (!SaleStore.isHeldThere(row) && Json.integer(row, "credit_set") == 1) {
            sales.queueGivenAmount(row, saleId);
        }
    }

    /** Takes lines that were saved on the server, but whose bill was not printed, back off it. */
    private void takeBack(List<Pair> pairs, User user) {
        for (Pair pair : pairs) {
            JsonObject now = sales.row(Json.id(pair.row));
            // Only a record that was created for this line; an unpriced line may have been added to an older one
            boolean ownRecord = now != null && !Json.isNull(now, "sent_after_id") && Json.id(pair.sale) > Json.number(now, "sent_after_id")
                && Math.abs(Json.number(pair.sale, "weight") - Json.number(pair.row, "weight")) < 0.001;
            if (ownRecord && deleteOnServer(Json.id(pair.sale), user)) {
                markNotSent(List.of(pair.row), true);
            } else {
                finishMove(List.of(pair), null, user);
            }
        }
    }

    private boolean deleteOnServer(long saleId, User user) {
        try {
            ApiResponse answer = server.send("DELETE", "/sales/" + saleId, null, user.getToken(), ServerClient.READ_TIMEOUT);
            return answer.isOk() || answer.getStatus() == 404;
        } catch (OfflineException e) {
            return false;
        }
    }

    /** Saves SQLite lines on the server; they stay in SQLite until finishMove. Throws when one is refused. */
    private List<Pair> upload(List<JsonObject> rows, User user) {
        List<Pair> pairs = new ArrayList<>();
        for (int i = 0; i < rows.size(); i += LINES_PER_REQUEST) {
            List<JsonObject> batch = rows.subList(i, Math.min(i + LINES_PER_REQUEST, rows.size()));
            markSent(batch, user);
            ApiResponse answer = saveOnServer(batch, user);
            List<JsonObject> results = answer.isOk() ? Json.objects(answer.getObject(), "results") : List.of();
            pairs.addAll(pair(batch, results));
            List<JsonObject> refused = results.stream().filter(result -> !Json.isTrue(result, "ok")).collect(Collectors.toList());
            if (!answer.isOk() && NOTHING_SAVED.contains(answer.getStatus())) {
                markNotSent(batch, false);
            } else {
                markNotSent(rowsOf(batch, refused), false);
            }
            if (!answer.isOk() || pairs.size() != i + batch.size()) {
                takeBack(pairs, user);
                String reason = refused.isEmpty() ? answer.getMessage() : Json.text(refused.get(0), "error");
                throw new ApiException(answer.isOk() ? 422 : answer.getStatus(), reason != null ? reason : "The bill could not be saved on the server.");
            }
        }
        return pairs;
    }

    private ApiResponse saveOnServer(List<JsonObject> rows, User user) {
        return server.send("POST", "/sales/bulk-store", Json.object("lines", toUploadLines(rows)), user.getToken(), ServerClient.WRITE_TIMEOUT);
    }

    private static List<JsonObject> rowsOf(List<JsonObject> rows, List<JsonObject> results) {
        Set<String> keys = results.stream().map(result -> Json.text(result, "client_key")).collect(Collectors.toSet());
        return rows.stream().filter(row -> keys.contains(Json.text(row, "upload_key"))).collect(Collectors.toList());
    }

    /** Before printing: the server must have every change of these records. */
    private void sendChangesOf(Collection<Long> hostedIds, User user) {
        if (isWaiting(hostedIds)) {
            outbox.send(user.getToken());
            if (isWaiting(hostedIds)) {
                throw new OfflineException(false);
            }
        }
    }

    private boolean isWaiting(Collection<Long> hostedIds) {
        Set<Long> waiting = outbox.waitingIds();
        return hostedIds.stream().anyMatch(waiting::contains);
    }

    private static List<JsonObject> filter(List<JsonObject> rows, boolean heldThere) {
        return rows.stream().filter(row -> SaleStore.isHeldThere(row) == heldThere).collect(Collectors.toList());
    }

    // ------------------------------------------------------------------ printing a customer bill

    /**
     * Prints a bill: its lines are saved on the server and get the bill number there, then they leave SQLite.
     *
     * @param request the body of the screen's print request
     * @param typed   answers for the lines that came with the request (see LocalApi), or null
     */
    public ApiResponse printCustomerBill(JsonObject request, List<JsonObject> typed, User user) {
        List<Long> ids = Json.ids(Json.array(request, "sales_ids"));
        if (typed != null) {
            typed.forEach(result -> ids.add((long) Json.number(result, LocalApi.LOCAL_ID_FIELD)));
        }
        SaleStore.Selection selection = sales.select(ids);
        if (selection.isEmpty()) {
            throw new ApiException(400, "No sales IDs provided.", Json.object("status", "error"));
        }
        List<JsonObject> held = filter(selection.getLocal(), true);
        List<JsonObject> fresh = filter(selection.getLocal(), false);
        Set<Long> there = new LinkedHashSet<>(selection.getHosted());
        there.addAll(SaleStore.hostedIds(held));
        sendChangesOf(there, user);

        List<Pair> pairs = new ArrayList<>();
        for (JsonObject row : held) {
            JsonObject sale = Json.merge(sales.toSale(row, user), sales.hostedRows(user).get(SaleStore.hostedId(row)));
            sale.addProperty("id", SaleStore.hostedId(row));
            pairs.add(new Pair(row, sale));
        }
        ApiResponse answer = fresh.isEmpty() ? sendPrint(request, there, null, user) : printWithNewLines(request, there, fresh, pairs, user);
        JsonObject data = answer.getObject();
        if (isPrintDone(answer)) {
            finishMove(pairs, Json.object("bill_printed", "Y", "Processed", "Y", "bill_no", Json.text(data, "bill_no")), user);
        }
        data.remove("results");
        if (typed != null) {
            data.add("results", printResults(typed, pairs, user));
        }
        return ApiResponse.json(answer.getStatus(), data);
    }

    private static boolean isPrintDone(ApiResponse answer) {
        return answer.isOk() && "success".equals(Json.text(answer.getObject(), "status"));
    }

    private ApiResponse sendPrint(JsonObject request, Collection<Long> hostedIds, List<JsonObject> newLines, User user) {
        JsonObject body = request.deepCopy();
        body.remove("lines");
        body.add("sales_ids", Json.element(hostedIds));
        if (newLines != null) {
            body.add("lines", toUploadLines(newLines));
        }
        return server.send("POST", "/sales/mark-printed", body, user.getToken(), ServerClient.WRITE_TIMEOUT);
    }

    /** Usual case: new lines are saved and the bill is printed with one request. The saved lines are added to pairs. */
    private ApiResponse printWithNewLines(JsonObject request, Set<Long> there, List<JsonObject> fresh, List<Pair> pairs, User user) {
        lists.ensure(ServerLists.ITEMS, user.getToken(), FRESH_ITEMS); // bag weights must be the server's current ones
        if (fresh.size() <= LINES_PER_REQUEST) {
            markSent(fresh, user);
            ApiResponse answer = sendPrint(request, there, fresh, user);
            if (NOTHING_SAVED.contains(answer.getStatus())) {
                markNotSent(fresh, false);
            }
            JsonObject data = answer.getObject();
            List<Pair> saved = pair(fresh, Json.objects(data, "results"));
            // A server version that does not know `lines` ignores them
            boolean linesIgnored = (answer.getStatus() == 400 || isPrintDone(answer)) && !data.has("results");
            if (!linesIgnored) {
                if (answer.isOk() && "lines_failed".equals(Json.text(data, "status"))) {
                    Set<Long> savedIds = saved.stream().map(pair -> Json.id(pair.row)).collect(Collectors.toSet());
                    markNotSent(fresh.stream().filter(row -> !savedIds.contains(Json.id(row))).collect(Collectors.toList()), false);
                    takeBack(saved, user);
                }
                pairs.addAll(saved);
                return answer;
            }
        }
        List<Pair> saved = upload(fresh, user);
        Set<Long> all = new LinkedHashSet<>(there);
        all.addAll(saleIds(saved));
        ApiResponse answer = sendPrint(request, all, null, user);
        if (!answer.isOk() && NOTHING_SAVED.contains(answer.getStatus())) {
            takeBack(saved, user);
        }
        pairs.addAll(saved);
        return answer;
    }

    private JsonArray printResults(List<JsonObject> typed, List<Pair> pairs, User user) {
        JsonArray results = new JsonArray();
        for (JsonObject result : typed) {
            long localId = (long) Json.number(result, LocalApi.LOCAL_ID_FIELD);
            JsonElement sale = pairs.stream().filter(pair -> Json.id(pair.row) == localId).map(pair -> (JsonElement) pair.sale).findFirst().orElse(result.get("sale"));
            Long movedTo = sales.movedTo(localId);
            if ((sale == null || sale.isJsonNull()) && movedTo != null) {
                sale = Json.merge(new JsonObject(), sales.hostedRows(user).get(movedTo));
                sale.getAsJsonObject().addProperty("id", movedTo);
            }
            JsonObject copy = result.deepCopy();
            copy.remove(LocalApi.LOCAL_ID_FIELD);
            copy.add("sale", sale);
            results.add(copy);
        }
        return results;
    }

    // ------------------------------------------------------------------ printing a supplier bill

    /**
     * A supplier bill gets its number from the server, so lines that are only in SQLite are saved there first.
     * Their customer bills are not printed yet: they also stay in SQLite, now with the supplier bill's number.
     */
    public ApiResponse printSupplierBill(JsonObject request, User user) {
        SaleStore.Selection selection = sales.select(Json.ids(Json.array(request, "transaction_ids")));
        List<JsonObject> fresh = filter(selection.getLocal(), false);
        Set<Long> ids = new LinkedHashSet<>(selection.getHosted());
        ids.addAll(SaleStore.hostedIds(selection.getLocal()));
        sendChangesOf(ids, user);
        List<Pair> pairs = new ArrayList<>();
        if (!fresh.isEmpty()) {
            lists.ensure(ServerLists.ITEMS, user.getToken(), FRESH_ITEMS);
            pairs = upload(fresh, user);
            ids.addAll(saleIds(pairs));
        }
        JsonObject body = request.deepCopy();
        body.add("transaction_ids", Json.element(ids));
        ApiResponse answer = server.send("POST", "/suppliers/mark-as-printed", body, user.getToken(), ServerClient.WRITE_TIMEOUT);
        String billNo = Json.text(answer.getObject(), "new_bill_no");
        if (answer.isOk() && billNo != null) {
            keepBoth(pairs, user);
            db.transaction(() -> selection.getLocal().stream().map(Json::id).filter(id -> sales.row(id) != null).forEach(id ->
                sales.update(id, Json.object("supplier_bill_printed", "Y", "supplier_bill_no", billNo, "synced_at", System.currentTimeMillis()))));
        } else if (!answer.isOk()) { // the server undoes a supplier bill that failed
            Map<Boolean, List<Pair>> byHeld = pairs.stream().collect(Collectors.partitioningBy(pair -> "N".equals(Json.text(pair.row, "bill_printed"))));
            takeBack(byHeld.get(false), user);
            keepBoth(byHeld.get(true), user);
        }
        return answer;
    }

    // ------------------------------------------------------------------ held bills: the same lines in both databases

    /** Saves held lines in the hosted database as well, without letting the cashier wait. */
    public void syncNow(User user) {
        if (!syncWaiting.compareAndSet(false, true)) {
            return;
        }
        lastSync = System.currentTimeMillis();
        jobs.start(() -> exclusive(() -> {
            syncWaiting.set(false);
            syncHeld(user);
            return null;
        }));
    }

    /** With every refresh of the screens, at most every 10 seconds. */
    public void syncInBackground(User user) {
        outbox.sendInBackground(user.getToken());
        boolean due = System.currentTimeMillis() - lastSync > CHECK_EVERY_MILLIS;
        if (due && db.get("SELECT 1 AS found FROM sales WHERE bill_printed = 'N' AND hosted_id IS NULL LIMIT 1") != null) {
            syncNow(user);
        }
    }

    /** Each login saves its own held lines, so the server knows whose they are. */
    public void syncHeld(User user) {
        long now = System.currentTimeMillis();
        List<JsonObject> waiting = db.all("SELECT * FROM sales WHERE bill_printed = 'N' AND hosted_id IS NULL AND UniqueCode = ? ORDER BY id", user.getId())
            .stream().filter(row -> Json.number(row, "retry_at") <= now && !(isSent(row) && now - Json.number(row, "sent_at") > KEY_KNOWN_MILLIS))
            .collect(Collectors.toList());
        if (waiting.isEmpty()) {
            return;
        }
        lists.ensure(ServerLists.ITEMS, user.getToken(), FRESH_ITEMS);
        for (List<JsonObject> batch : batches(waiting)) {
            List<JsonObject> rows = batch.stream().map(row -> sales.row(Json.id(row))).filter(row -> row != null && !SaleStore.isHeldThere(row))
                .collect(Collectors.toList());
            if (!rows.isEmpty() && !syncBatch(rows, user)) {
                return;
            }
        }
    }

    private static boolean isSent(JsonObject row) {
        return Json.integer(row, "sent") == 1;
    }

    /**
     * The server adds an unpriced line to an open one of the same item. Sent one at a time, each closed before
     * the next, they stay separate.
     */
    private static List<List<JsonObject>> batches(List<JsonObject> rows) {
        List<List<JsonObject>> batches = new ArrayList<>();
        List<JsonObject> priced = new ArrayList<>();
        for (JsonObject row : rows) {
            if (Json.number(row, "price_per_kg") == 0) {
                batches.add(List.of(row));
            } else {
                priced.add(row);
            }
        }
        for (int i = 0; i < priced.size(); i += LINES_PER_REQUEST) {
            batches.add(priced.subList(i, Math.min(i + LINES_PER_REQUEST, priced.size())));
        }
        return batches;
    }

    /** Returns false when the rest must wait. */
    private boolean syncBatch(List<JsonObject> rows, User user) {
        markSent(rows, user);
        ApiResponse answer;
        try {
            answer = saveOnServer(rows, user);
        } catch (OfflineException e) {
            if (e.isNeverSent()) {
                markNotSent(rows, false);
            }
            throw e;
        }
        if (!answer.isOk()) {
            if (NOTHING_SAVED.contains(answer.getStatus()) && answer.getStatus() != 401) {
                tryLater(rows, answer.getMessage());
            }
            return false;
        }
        List<JsonObject> results = Json.objects(answer.getObject(), "results");
        List<JsonObject> refused = results.stream().filter(result -> !Json.isTrue(result, "ok")).collect(Collectors.toList());
        if (!refused.isEmpty()) {
            tryLater(rowsOf(rows, refused), Json.text(refused.get(0), "error"));
        }
        // Saved before, but deleted there since: a new line
        markNotSent(rowsOf(rows, results.stream().filter(result -> Json.isTrue(result, "ok") && Json.child(result, "sale") == null).collect(Collectors.toList())), true);
        keepBoth(pair(rows, results), user);
        outbox.send(user.getToken());
        return Json.number(rows.get(0), "price_per_kg") != 0 || outbox.isEmpty();
    }

    private void tryLater(List<JsonObject> rows, String reason) {
        markNotSent(rows, false);
        rows.forEach(row -> db.run("UPDATE sales SET retry_at = ? WHERE id = ?", System.currentTimeMillis() + RETRY_REFUSED_MILLIS, Json.id(row)));
        LOG.log(Level.WARNING, "{0} held line(s) not saved on the server yet: {1}", new Object[] {rows.size(), reason});
    }

    /** These SQLite lines now also exist in the hosted database. */
    private void keepBoth(List<Pair> pairs, User user) {
        Map<Boolean, List<Pair>> byPrinted = pairs.stream().collect(Collectors.partitioningBy(pair -> SaleStore.isPrinted(pair.sale)));
        finishMove(byPrinted.get(true), null, user); // printed there meanwhile
        db.transaction(() -> {
            List<Long> toClose = new ArrayList<>();
            for (Pair pair : byPrinted.get(false)) {
                keepBoth(pair, user, toClose);
            }
            if (!toClose.isEmpty()) {
                outbox.add("POST", "/sales/mark-all-processed", Json.object("sales_ids", toClose), toClose);
            }
        });
        outbox.sendInBackground(user.getToken());
    }

    private void keepBoth(Pair pair, User user, List<Long> toClose) {
        long id = Json.id(pair.row);
        long saleId = Json.id(pair.sale);
        JsonObject now = sales.row(id);
        if (now == null) {
            return;
        }
        boolean unpriced = Json.number(now, "price_per_kg") == 0;
        JsonObject other = db.get("SELECT * FROM sales WHERE hosted_id = ? AND id <> ?", saleId, id);
        if (other != null) { // the server added this line to another one
            sales.takeOver(other, pair.sale);
            sales.removeMoved(now, saleId);
            return;
        }
        db.run("UPDATE sales SET hosted_id = ?, hosted_by = ?, synced_at = ?, retry_at = NULL, sent = 0, sent_at = NULL, sent_after_id = NULL,"
            + " sent_by = NULL WHERE id = ?", saleId, user.getId(), System.currentTimeMillis(), id);
        // An unpriced line can have been added to an older record there, which then has the weight of both
        if (unpriced && saleId <= Json.number(now, "sent_after_id")) {
            sales.takeOver(now, pair.sale);
        } else if (!sameLine(now, pair.sale)) {
            sales.queueEdit(sales.row(id)); // edited here while it was on its way
        }
        if (Json.integer(now, "credit_set") == 1) {
            sales.queueGivenAmount(sales.row(id));
        }
        if (unpriced || "Y".equals(Json.text(now, "Processed"))) {
            toClose.add(saleId);
        }
    }

    // ------------------------------------------------------------------ lines without a clear answer

    public void settleInBackground(User user) {
        long now = System.currentTimeMillis();
        if (now - lastSettle < CHECK_EVERY_MILLIS
            || db.get("SELECT 1 AS found FROM sales WHERE sent = 1 AND sent_at < ? LIMIT 1", now - ANSWER_LATE_MILLIS) == null) {
            return;
        }
        lastSettle = now;
        jobs.start(() -> exclusive(() -> {
            settle(user);
            return null;
        }));
    }

    /**
     * Lines that were sent without a clear answer (connection lost while printing): look for them on the server.
     * There and printed: the move is finished. There but not printed: taken back.
     * Not there after a minute: it never arrived, the line is an ordinary SQLite record again.
     */
    public void settle(User user) {
        List<JsonObject> waiting = db.all("SELECT * FROM sales WHERE sent = 1 ORDER BY id").stream().filter(row -> canJudge(row, user)).collect(Collectors.toList());
        if (waiting.isEmpty()) {
            return;
        }
        ApiResponse answer = server.send("GET", "/sales", null, user.getToken(), ServerClient.LIST_TIMEOUT);
        if (!answer.isOk()) {
            return;
        }
        List<JsonObject> there = Json.objects(answer.getObject(), "sales");
        Set<Long> taken = new HashSet<>();
        db.all("SELECT hosted_id FROM moved UNION SELECT hosted_id FROM sales WHERE hosted_id IS NOT NULL").forEach(row -> taken.add(SaleStore.hostedId(row)));
        for (JsonObject row : waiting) {
            boolean late = System.currentTimeMillis() - Json.number(row, "sent_at") > SETTLE_AFTER_MILLIS;
            JsonObject sale = there.stream().filter(s -> Json.id(s) > Json.number(row, "sent_after_id") && !taken.contains(Json.id(s)) && sameLine(s, row))
                .findFirst().orElse(null);
            if (sale != null) {
                taken.add(Json.id(sale));
                Pair pair = new Pair(row, sale);
                if (SaleStore.isPrinted(sale) || "Y".equals(Json.text(sale, "supplier_bill_printed"))) {
                    finishMove(List.of(pair), null, user);
                } else if (late) {
                    takeBack(List.of(pair), user);
                }
            } else if (late) {
                markNotSent(List.of(row), true);
            }
        }
    }

    private static boolean canJudge(JsonObject row, User user) {
        // Role "User" gets only its own records, so it cannot judge the lines another login sent
        boolean inThisList = !user.seesOnlyOwnRecords() || user.getId().equals(Json.text(row, "sent_by"));
        // Own held lines are simply sent again with the same key as long as the server remembers it
        boolean sentAgain = "N".equals(Json.text(row, "bill_printed")) && user.getId().equals(Json.text(row, "UniqueCode"))
            && System.currentTimeMillis() - Json.number(row, "sent_at") < KEY_KNOWN_MILLIS;
        return inThisList && !sentAgain;
    }

    /** Finds out where lines without a clear answer are. Waits at most 8 seconds. */
    public void findOut(User user) {
        Thread worker = new Thread(() -> lock.locked(() -> {
            try {
                return exclusive(() -> {
                    syncHeld(user);
                    settle(user);
                    return null;
                });
            } catch (ApiException e) {
                LOG.log(Level.FINE, "Not found out yet", e);
                return null;
            }
        }), "find-out");
        worker.setDaemon(true);
        worker.start();
        lock.unlocked(() -> {
            try {
                worker.join(ANSWER_LATE_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        });
    }
}
