package lk.saralanka.desktop.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongPredicate;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Stands between the screens and the hosted Laravel API.
 *
 * <ul>
 * <li>Lines of the bill being typed are in SQLite on this computer only.</li>
 * <li>F5 (hold): the bill stays in SQLite and is also saved in the hosted database. Every later change is made in both.</li>
 * <li>Printing a bill: its lines are only in the hosted database.</li>
 * <li>The sales list and the supplier bill screen show hosted and SQLite records, each line once.</li>
 * <li>Everything else (reports, loans, ...) is passed to the hosted API as it is. Nothing of it is kept here.</li>
 * </ul>
 *
 * <p>Two computers can work on one SQLite file: the second one sends its requests here. Every request says which
 * computer ("station") it comes from. A bill that is still being typed is shown only on its own computer.
 */
public class LocalApi implements BillingApi {

    static final String LOCAL_ID_FIELD = "localId";

    private static final Logger LOG = Logger.getLogger(LocalApi.class.getName());
    private static final Pattern ONE_SALE = Pattern.compile("/sales/(\\d+)(/given-amount|/update-supplier)?");
    private static final Pattern GIVEN_AMOUNT = Pattern.compile("/sales/customer/given-amount/(.+)");
    private static final Pattern SUPPLIER_DETAILS = Pattern.compile("/suppliers/([^/]+)/(unprinted-details|details)");

    private final LocalDb db;
    private final DataLock lock;
    private final ServerClient server;
    private final BackgroundJobs jobs;
    private final ServerLists lists;
    private final Outbox outbox;
    private final SaleStore sales;
    private final BillTransfer transfer;
    private final SupplierScreen supplierScreen;
    private final LongPredicate confirmDayProcess;

    /** @param confirmDayProcess asked with the number of unprinted lines before the day process */
    public LocalApi(LocalDb db, DataLock lock, ServerClient server, LongPredicate confirmDayProcess) {
        this.db = db;
        this.lock = lock;
        this.server = server;
        this.confirmDayProcess = confirmDayProcess;
        jobs = new BackgroundJobs(lock);
        lists = new ServerLists(db, server, jobs);
        outbox = new Outbox(db, server, lock, jobs);
        sales = new SaleStore(db, lists, outbox);
        transfer = new BillTransfer(db, server, lists, sales, outbox, lock, jobs);
        supplierScreen = new SupplierScreen(server, lists, sales);
    }

    // ------------------------------------------------------------------ requests

    @Override
    public ApiResponse handle(ApiRequest request) {
        return lock.locked(() -> {
            try {
                return route(request);
            } catch (ApiException e) {
                return e.toResponse();
            } catch (RuntimeException e) {
                LOG.log(Level.SEVERE, request.getMethod() + " " + request.getPath(), e);
                return new ApiException(500, "Desktop app error: " + e.getMessage()).toResponse();
            }
        });
    }

    private ApiResponse route(ApiRequest request) {
        String method = request.getMethod();
        String path = request.getPath();
        switch (method + " " + path) {
            case "POST /login":
                return login(request);
            case "GET /sales":
                return salesList(request);
            case "GET /sales/changes":
                return salesChanges(request);
            case "GET /sales/all-sales-data":
                return allSalesData(request);
            case "POST /sales":
                return storeOne(request);
            case "POST /sales/bulk-store":
                return storeLines(request);
            case "POST /sales/mark-all-processed":
                return hold(request);
            case "POST /sales/mark-printed":
                return transfer.exclusive(() -> printCustomerBill(request));
            case "POST /sales/process-day":
                return processDay(request);
            case "PUT /sales/bulk-update-supplier":
                return changeMany(request, "transaction_ids");
            case "POST /sales/bulk-update-supplier":
            case "POST /sales/bulk-update-customer":
                return changeMany(request, "sale_ids");
            case "GET /suppliers/screen":
                return supplierScreen.read(request.getParameters(), user(request));
            case "GET /suppliers/known-bill":
                return supplierScreen.readKnown(request.getParameters(), user(request));
            case "GET /suppliers/bill-status-summary":
                return supplierSummary(request);
            case "POST /suppliers/mark-as-printed":
                supplierScreen.forgetUnprinted(Json.textOrEmpty(request.getJson(), "supplier_code"), user(request));
                return transfer.exclusive(() -> transfer.printSupplierBill(request.getJson(), user(request)));
            case "POST /suppliers/resend-sms":
                return forwardWithHostedIds(request, "transaction_ids");
            default:
                return routeByPattern(request);
        }
    }

    private ApiResponse routeByPattern(ApiRequest request) {
        String path = request.getPath();
        boolean reads = request.getMethod().equals("GET");
        Matcher sale = ONE_SALE.matcher(path);
        if (sale.matches() && (request.getMethod().equals("PUT") || request.getMethod().equals("DELETE"))) {
            return changeOne(request, Long.parseLong(sale.group(1)), sale.group(2) == null ? "" : sale.group(2));
        }
        Matcher givenAmount = GIVEN_AMOUNT.matcher(path);
        if (reads && givenAmount.matches()) {
            return givenAmount(request, ApiRequest.decode(givenAmount.group(1)));
        }
        Matcher details = SUPPLIER_DETAILS.matcher(path);
        if (reads && details.matches()) {
            return supplierDetails(request, ApiRequest.decode(details.group(1)));
        }
        if (reads && ServerLists.isCached(path) && request.getQuery().isEmpty()) {
            return lists.fetchOrCopy(path, request.getToken());
        }
        ApiResponse answer = server.pass(request);
        if (!reads && answer.isOk() && path.startsWith(ServerLists.COMMISSIONS)) {
            try {
                lists.fetch(ServerLists.COMMISSIONS, request.getToken(), ServerClient.READ_TIMEOUT); // SQLite lines get the new commission
            } catch (OfflineException e) {
                LOG.log(Level.FINE, "Read with the next refresh", e);
            }
        }
        return answer;
    }

    @Override
    public ApiResponse file(String path) {
        try {
            return lock.locked(() -> server.file(path));
        } catch (OfflineException e) {
            return e.toResponse();
        }
    }

    /** Sends the request to the server with another JSON body. */
    private ApiResponse forward(ApiRequest request, JsonElement body) {
        return server.send(request.getMethod(), request.getPath(), body, request.getToken(), ServerClient.WRITE_TIMEOUT);
    }

    private ApiResponse read(ApiRequest request, java.time.Duration timeout) {
        return server.send("GET", request.getPath() + request.getQuery(), null, request.getToken(), timeout);
    }

    // ------------------------------------------------------------------ login

    private static String hash(String token) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte value : MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private ApiResponse login(ApiRequest request) {
        ApiResponse answer = forward(request, request.getJson());
        JsonObject user = Json.child(answer.getObject(), "user");
        String token = Json.text(answer.getObject(), "token");
        if (answer.isOk() && user != null && token != null) {
            String id = Json.isNull(user, "user_id") ? Json.text(user, "id") : Json.text(user, "user_id");
            db.run("INSERT OR REPLACE INTO logins(token_hash, user, at) VALUES (?, ?, ?)", hash(token),
                Json.write(Json.object("user_id", id, "role", Json.text(user, "role"))), System.currentTimeMillis());
        }
        return answer;
    }

    private User user(ApiRequest request) {
        JsonObject login = request.getToken() == null ? null : db.get("SELECT user FROM logins WHERE token_hash = ?", hash(request.getToken()));
        if (login == null) {
            throw new ApiException(401, "Unauthenticated.");
        }
        JsonObject user = Json.parse(Json.text(login, "user")).getAsJsonObject();
        return new User(Json.text(user, "user_id"), Json.text(user, "role"), request.getStation(), request.getToken());
    }

    // ------------------------------------------------------------------ lists

    private void startBackgroundWork(User user) {
        lists.refreshInBackground(user.getToken());
        transfer.settleInBackground(user);
        transfer.syncInBackground(user);
    }

    private ApiResponse salesList(ApiRequest request) {
        User user = user(request);
        startBackgroundWork(user);
        long since = System.currentTimeMillis();
        ApiResponse answer;
        try {
            answer = read(request, ServerClient.LIST_TIMEOUT);
        } catch (OfflineException e) {
            // No internet: the last known hosted list and this computer's records
            return ApiResponse.ok(Json.object("sales", withOwnSales(sales.hostedRows(user).values(), user), "as_of", null, "offline", true));
        }
        if (!answer.isOk()) {
            return answer;
        }
        List<JsonObject> there = Json.objects(answer.getObject(), "sales");
        sales.setHostedRows(user, there);
        sales.followHosted(user, since);
        return ApiResponse.ok(Json.object("sales", withOwnSales(there, user), "as_of", Json.text(answer.getObject(), "as_of")));
    }

    private JsonArray withOwnSales(Collection<JsonObject> hosted, User user) {
        JsonArray all = Json.element(sales.visibleHosted(user, hosted)).getAsJsonArray();
        all.addAll(sales.toSales(sales.rows(user), user));
        return all;
    }

    private ApiResponse salesChanges(ApiRequest request) {
        User user = user(request);
        startBackgroundWork(user);
        long since = System.currentTimeMillis();
        ApiResponse answer = read(request, ServerClient.READ_TIMEOUT);
        if (!answer.isOk()) {
            return answer;
        }
        JsonObject data = answer.getObject();
        List<Long> ids = Json.ids(Json.array(data, "ids"));
        List<JsonObject> changed = Json.objects(data, "changed");
        rememberChanges(user, ids, changed);
        sales.followHosted(user, since);

        JsonArray own = sales.toSales(sales.rows(user), user);
        List<Long> allIds = new ArrayList<>(ids);
        allIds.removeAll(sales.hiddenIds(user));
        Json.objects(own).forEach(sale -> allIds.add(Json.id(sale)));
        JsonArray allChanged = Json.element(sales.visibleHosted(user, changed)).getAsJsonArray();
        allChanged.addAll(own);
        return ApiResponse.ok(Json.merge(data, Json.object("ids", allIds, "changed", allChanged)));
    }

    private void rememberChanges(User user, List<Long> openIds, List<JsonObject> changed) {
        Map<Long, JsonObject> known = sales.hostedRows(user);
        Map<Long, JsonObject> next = new LinkedHashMap<>(known);
        changed.forEach(sale -> next.put(Json.id(sale), sale));
        next.keySet().retainAll(new java.util.HashSet<>(openIds));
        if (!next.equals(known)) {
            sales.setHostedRows(user, next.values());
        }
    }

    private ApiResponse allSalesData(ApiRequest request) {
        User user = user(request);
        ApiResponse answer = read(request, ServerClient.LIST_TIMEOUT);
        if (!answer.isOk()) {
            return answer;
        }
        List<JsonObject> own = sales.rows(user);
        java.util.Collections.reverse(own); // the newest first
        JsonArray all = sales.toSales(own, user);
        all.addAll(Json.element(sales.visibleHosted(user, Json.objects(answer.getObject(), "sales"))).getAsJsonArray());
        return ApiResponse.ok(Json.merge(answer.getObject(), Json.object("sales", all, "count", all.size())));
    }

    private ApiResponse givenAmount(ApiRequest request, String customerCode) {
        return sales.rows(user(request)).stream()
            .filter(row -> Json.code(row, "customer_code").equals(Json.code(customerCode)) && !Json.isNull(row, "given_amount"))
            .max(Comparator.comparing(row -> Json.textOrEmpty(row, "updated_at")))
            .map(row -> ApiResponse.ok(Json.object("success", true, "given_amount", row.get("given_amount"))))
            .orElseGet(() -> server.pass(request));
    }

    private ApiResponse supplierSummary(ApiRequest request) {
        User user = user(request);
        ApiResponse answer = read(request, ServerClient.READ_TIMEOUT);
        return answer.isOk() ? ApiResponse.ok(supplierScreen.addOwnSuppliers(answer.getObject(), user)) : answer;
    }

    private ApiResponse supplierDetails(ApiRequest request, String supplierCode) {
        User user = user(request);
        ApiResponse answer = read(request, ServerClient.READ_TIMEOUT);
        boolean isList = answer.isOk() && answer.getData().isJsonArray();
        return isList ? ApiResponse.ok(supplierScreen.addOwnLines(answer.getArray(), supplierCode, user)) : answer;
    }

    // ------------------------------------------------------------------ new lines

    private static boolean isForPrintedBill(JsonObject line) {
        return "Y".equals(Json.text(line, "bill_printed"));
    }

    private ApiResponse storeOne(ApiRequest request) {
        User user = user(request);
        JsonObject line = request.getJson();
        if (isForPrintedBill(line)) {
            return server.pass(request);
        }
        lists.ensureForSaving(user.getToken());
        String error = sales.validate(line);
        if (error != null) {
            throw new ApiException(422, error);
        }
        return ApiResponse.ok(Json.object("success", true, "message", "Saved on this computer", "data", sales.toSale(sales.saveLine(line, user), user)));
    }

    private ApiResponse storeLines(ApiRequest request) {
        User user = user(request);
        List<JsonObject> lines = Json.objects(request.getJson(), "lines");
        if (lines.isEmpty()) {
            throw new ApiException(422, "The lines field is required.");
        }
        if (lines.stream().anyMatch(LocalApi::isForPrintedBill)) {
            return server.pass(request); // belongs to the hosted bill
        }
        lists.ensureForSaving(user.getToken());
        List<JsonObject> results = saveScreenLines(lines, user);
        for (JsonObject result : results) {
            Long movedTo = Json.child(result, "sale") == null ? sales.movedTo((long) Json.number(result, LOCAL_ID_FIELD)) : null;
            if (movedTo != null) {
                result.add("sale", Json.element(sales.hostedRows(user).get(movedTo)));
            }
            result.remove(LOCAL_ID_FIELD);
        }
        return ApiResponse.ok(Json.object("success", true, "results", results));
    }

    /** Saves the lines a screen sends. Each line has the screen's own key, so sending it again does not save it twice. */
    private List<JsonObject> saveScreenLines(List<JsonObject> lines, User user) {
        return lines.stream().map(line -> saveScreenLine(line, user)).collect(Collectors.toList());
    }

    private JsonObject saveScreenLine(JsonObject line, User user) {
        String key = Json.text(line, "client_key");
        JsonObject known = key == null ? null : db.get("SELECT local_id FROM line_keys WHERE client_key = ?", key);
        if (known != null) {
            long id = (long) Json.number(known, "local_id");
            JsonObject row = sales.row(id);
            return Json.object("client_key", key, "ok", true, "sale", row == null ? null : sales.toSale(row, user), LOCAL_ID_FIELD, id);
        }
        String error = key == null ? "The client key field is required." : sales.validate(line);
        if (error != null) {
            return Json.object("client_key", key, "ok", false, "error", error);
        }
        JsonObject row = db.transaction(() -> {
            JsonObject saved = sales.saveLine(line, user);
            db.run("INSERT INTO line_keys(client_key, local_id, at) VALUES (?, ?, ?)", key, Json.id(saved), System.currentTimeMillis());
            return saved;
        });
        return Json.object("client_key", key, "ok", true, "sale", sales.toSale(row, user), LOCAL_ID_FIELD, Json.id(row));
    }

    // ------------------------------------------------------------------ changes of one line

    private ApiResponse changeOne(ApiRequest request, long id, String action) {
        User user = user(request);
        SaleStore.Selection selection = sales.select(List.of(id));
        if (selection.isEmpty()) {
            throw new ApiException(404, "This record no longer exists.");
        }
        if (selection.getLocal().isEmpty()) {
            return changeHosted(request, selection.getHosted().iterator().next(), action, user);
        }
        boolean deletes = request.getMethod().equals("DELETE");
        makeEditable(selection.getLocal(), deletes, user);
        JsonObject row = sales.row(id);
        if (row == null) {
            return changeOne(request, id, action); // it turned out to be on the server already
        }
        ApiResponse answer;
        if (deletes) {
            answer = deleteLocal(row);
        } else if (action.equals("/given-amount")) {
            answer = changeGivenAmount(row, request.getJson(), user);
        } else if (action.equals("/update-supplier")) {
            db.transaction(() -> sales.move(List.of(row), Json.text(request.getJson(), "supplier_code"), Json.text(request.getJson(), "customer_code")));
            answer = ApiResponse.ok(Json.object("message", "Record updated successfully", "data", sales.toSale(sales.row(id), user)));
        } else {
            answer = editLocal(row, request.getJson(), user);
        }
        outbox.sendInBackground(user.getToken());
        return answer;
    }

    /**
     * A line that is being sent, or whose last sending got no clear answer, may already be on the server: find out
     * before changing it. A held line can be edited meanwhile; the difference is sent when the answer is known.
     */
    private void makeEditable(List<JsonObject> rows, boolean deleting, User user) {
        if (rows.stream().noneMatch(row -> Json.integer(row, "sent") == 1)) {
            return;
        }
        transfer.findOut(user);
        for (JsonObject row : rows) {
            JsonObject now = sales.row(Json.id(row));
            if (now != null && Json.integer(now, "sent") == 1 && (deleting || !"N".equals(Json.text(now, "bill_printed")))) {
                throw new ApiException(423, "මෙම බිල සර්වරයට යවමින් පවතී. විනාඩියකින් නැවත උත්සාහ කරන්න. / "
                    + "This bill is still being sent to the server. Please try again in a minute.");
            }
        }
    }

    private ApiResponse deleteLocal(JsonObject row) {
        db.transaction(() -> {
            db.run("DELETE FROM sales WHERE id = ?", Json.id(row));
            if (SaleStore.isHeldThere(row)) {
                outbox.add("DELETE", "/sales/" + SaleStore.hostedId(row), null, List.of(SaleStore.hostedId(row)));
            }
        });
        return ApiResponse.ok(Json.object("success", true, "message", "Sales record deleted successfully."));
    }

    private ApiResponse changeGivenAmount(JsonObject row, JsonObject data, User user) {
        if (!Json.isNumeric(data, "given_amount") || Json.number(data, "given_amount") < 0) {
            throw new ApiException(422, "The given amount field must be a number.");
        }
        long id = Json.id(row);
        String credit = "Y".equals(Json.text(data, "credit_transaction")) ? "Y" : "N";
        sales.update(id, Json.object("given_amount", Json.number(data, "given_amount"), "credit_transaction", credit, "credit_set", 1));
        if (SaleStore.isHeldThere(row)) {
            sales.queueGivenAmount(sales.row(id));
        }
        return ApiResponse.ok(Json.object("status", "success", "message", "Given amount and credit status updated successfully",
            "sale", sales.toSale(sales.row(id), user)));
    }

    private ApiResponse editLocal(JsonObject row, JsonObject data, User user) {
        JsonObject line = data.deepCopy();
        if (Json.textOrEmpty(line, "supplier_code").isEmpty()) {
            line.add("supplier_code", row.get("supplier_code"));
        }
        String error = sales.validate(line);
        if (error != null) {
            throw new ApiException(422, error);
        }
        for (String field : List.of("weight", "price_per_kg", "packs")) {
            if (Json.number(line, field) < 0) {
                throw new ApiException(422, "The " + field.replace('_', ' ') + " field must be at least 0.");
            }
        }
        double price = Json.number(line, "price_per_kg");
        boolean withRelated = Json.isTrue(line, "update_related_price");
        boolean sentWithEdit = db.transaction(() -> saveEdit(row, line, price, withRelated, user));
        if (!withRelated) {
            return ApiResponse.ok(Json.object("success", true, "sales", List.of(sales.toSale(sales.row(Json.id(row)), user))));
        }
        JsonArray changed = sales.toSales(sales.rows(user).stream().filter(other -> sameItemAndCustomer(other, line)).collect(Collectors.toList()), user);
        if (!sentWithEdit) {
            changed.addAll(changeRelatedOnServer(line, price, user));
        }
        return ApiResponse.ok(Json.object("success", true, "sales", changed));
    }

    /** Returns true when the change goes to the hosted database with the edit of a held line. */
    private boolean saveEdit(JsonObject row, JsonObject line, double price, boolean withRelated, User user) {
        long id = Json.id(row);
        double weight = Json.number(line, "weight");
        JsonObject changes = Json.object("customer_code", Json.text(line, "customer_code"),
            "customer_name", Json.isNull(line, "customer_name") ? row.get("customer_name") : line.get("customer_name"),
            "supplier_code", Json.text(line, "supplier_code"), "code", Json.text(line, "item_code"), "item_code", Json.text(line, "item_code"),
            "item_name", Json.text(line, "item_name"), "weight", weight, "packs", Json.integer(line, "packs"), "price_per_kg", price,
            "given_amount", Json.isNumeric(line, "given_amount") ? Json.number(line, "given_amount") : row.get("given_amount"),
            "bill_printed", "N".equals(Json.text(line, "bill_printed")) ? "N" : row.get("bill_printed"), "updated", "Y");
        sales.update(id, Json.merge(changes, lists.amounts(weight, price, Json.text(line, "supplier_code"))));

        List<Long> ids = new ArrayList<>(List.of(id));
        if (withRelated) {
            ids.addAll(sales.changeRelatedPrice(line, price, user, id));
        }
        // One edit is enough: the server gives the price to the related lines itself
        List<JsonObject> held = ids.stream().map(sales::row).filter(SaleStore::isHeldThere).collect(Collectors.toList());
        if (held.isEmpty()) {
            return false;
        }
        sales.queueEdit(held.get(0), withRelated, SaleStore.hostedIds(held));
        return true;
    }

    private static boolean sameItemAndCustomer(JsonObject a, JsonObject b) {
        return Json.code(a, "customer_code").equals(Json.code(b, "customer_code")) && Json.code(a, "item_code").equals(Json.code(b, "item_code"))
            && Json.code(a, "supplier_code").equals(Json.code(b, "supplier_code"));
    }

    /** The price also goes to this customer's unprinted lines of the item that are only in the hosted database. */
    private JsonArray changeRelatedOnServer(JsonObject line, double price, User user) {
        JsonObject related = sales.visibleHosted(user, sales.hostedRows(user).values()).stream()
            .filter(sale -> !SaleStore.isPrinted(sale) && sameItemAndCustomer(sale, line)).findFirst().orElse(null);
        if (related == null) {
            return new JsonArray();
        }
        double weight = Json.number(related, "weight");
        JsonObject edit = Json.merge(line.deepCopy(), Json.object("weight", weight, "packs", Json.integer(related, "packs"), "given_amount", null,
            "bill_no", null, "bill_printed", null, "total", weight * price));
        try {
            ApiResponse answer = server.send("PUT", "/sales/" + Json.id(related), edit, user.getToken(), ServerClient.WRITE_TIMEOUT);
            if (answer.isOk()) {
                return Json.array(answer.getObject(), "sales");
            }
        } catch (OfflineException e) {
            LOG.log(Level.FINE, "No answer", e);
        }
        LOG.log(Level.WARNING, "Related price was not changed on the server for sale {0}", Json.id(related));
        return new JsonArray();
    }

    private ApiResponse changeHosted(ApiRequest request, long hostedId, String action, User user) {
        JsonObject data = request.getBody() == null ? null : request.getJson();
        ApiResponse answer = server.send(request.getMethod(), "/sales/" + hostedId + action, data, user.getToken(), ServerClient.WRITE_TIMEOUT);
        boolean priceChanged = answer.isOk() && request.getMethod().equals("PUT") && action.isEmpty() && Json.isTrue(data, "update_related_price");
        if (!priceChanged) {
            return answer;
        }
        JsonObject result = answer.getObject();
        JsonObject edited = Json.objects(result, "sales").stream().filter(sale -> Json.id(sale) == hostedId).findFirst().orElse(null);
        if (edited != null && !SaleStore.isPrinted(edited)) {
            List<Long> ids = db.transaction(() -> sales.changeRelatedPrice(edited, Json.number(edited, "price_per_kg"), user, 0));
            result.getAsJsonArray("sales").addAll(sales.toSales(ids.stream().map(sales::row).collect(Collectors.toList()), user));
        }
        return ApiResponse.ok(result);
    }

    // ------------------------------------------------------------------ changes of several lines

    private ApiResponse changeMany(ApiRequest request, String idField) {
        User user = user(request);
        JsonObject data = request.getJson();
        List<Long> ids = Json.ids(Json.array(data, idField));
        makeEditable(sales.select(ids).getLocal(), false, user);
        SaleStore.Selection selection = sales.select(ids);
        String supplier = Json.textOrEmpty(data, "supplier_code");
        String customer = Json.textOrEmpty(data, "customer_code");
        if (supplier.isEmpty() && customer.isEmpty()) {
            throw new ApiException(422, "Provide at least one of supplier_code or customer_code.");
        }
        if (selection.getLocal().isEmpty()) {
            return forwardWithHostedIds(request, idField);
        }
        JsonArray changed = new JsonArray();
        int count = selection.getLocal().size();
        if (!selection.getHosted().isEmpty()) {
            ApiResponse answer = forwardWithHostedIds(request, idField);
            if (!answer.isOk()) {
                return answer;
            }
            changed.addAll(Json.array(answer.getObject(), "sales"));
            count += Json.isNull(answer.getObject(), "updated_count") ? changed.size() : Json.integer(answer.getObject(), "updated_count");
        }
        db.transaction(() -> sales.move(selection.getLocal(), supplier, customer));
        outbox.sendInBackground(user.getToken());
        changed.addAll(sales.toSales(selection.getLocal().stream().map(row -> sales.row(Json.id(row))).collect(Collectors.toList()), user));
        return ApiResponse.ok(Json.object("success", true, "sales", changed, "updated_count", count, "message", count + " records updated successfully"));
    }

    private ApiResponse forwardWithHostedIds(ApiRequest request, String idField) {
        JsonObject data = request.getJson();
        data.add(idField, Json.element(sales.select(Json.ids(Json.array(data, idField))).getHosted()));
        return forward(request, data);
    }

    /** F5: the bill goes to the unprinted list. Its SQLite lines stay there and are also saved in the hosted database. */
    private ApiResponse hold(ApiRequest request) {
        User user = user(request);
        JsonObject data = request.getJson();
        List<Long> ids = Json.ids(Json.array(data, "sales_ids"));
        SaleStore.Selection selection = sales.select(ids);
        if (ids.isEmpty() || !selection.getHosted().isEmpty()) {
            ApiResponse answer = ids.isEmpty() ? forward(request, data) : forwardWithHostedIds(request, "sales_ids");
            if (!answer.isOk()) {
                return answer;
            }
        }
        List<JsonObject> open = (ids.isEmpty() ? sales.rows(user) : selection.getLocal()).stream()
            .filter(row -> "N".equals(Json.text(row, "Processed"))).collect(Collectors.toList());
        db.transaction(() -> {
            open.forEach(row -> sales.update(Json.id(row), Json.object("Processed", "Y",
                "bill_printed", Json.isNull(row, "bill_printed") ? "N" : row.get("bill_printed"))));
            List<Long> hostedIds = SaleStore.hostedIds(open);
            if (!hostedIds.isEmpty()) {
                outbox.add("POST", "/sales/mark-all-processed", Json.object("sales_ids", hostedIds), hostedIds);
            }
        });
        transfer.syncNow(user); // in the background: F5 does not wait for the internet
        return ApiResponse.ok(Json.object("success", true, "message", "The bill was moved to the unprinted list."));
    }

    private ApiResponse printCustomerBill(ApiRequest request) {
        User user = user(request);
        JsonObject data = request.getJson();
        List<JsonObject> lines = Json.objects(data, "lines");
        List<JsonObject> typed = null;
        if (!lines.isEmpty()) { // lines typed just before printing
            lists.ensureForSaving(user.getToken());
            typed = saveScreenLines(lines, user);
            if (typed.stream().anyMatch(result -> !Json.isTrue(result, "ok"))) {
                typed.forEach(result -> result.remove(LOCAL_ID_FIELD));
                return ApiResponse.ok(Json.object("status", "lines_failed", "results", typed));
            }
        }
        return transfer.printCustomerBill(data, typed, user);
    }

    // ------------------------------------------------------------------ day process

    private ApiResponse processDay(ApiRequest request) {
        User user = user(request);
        // Held bills belong to this day: make sure the server has them and their last changes
        attempt(() -> transfer.exclusive(() -> {
            transfer.syncHeld(user);
            outbox.send(user.getToken());
            return null;
        }));
        if (!outbox.isEmpty()) {
            throw new ApiException(503, "Some changes are not saved on the server yet. Check the internet connection and try again.",
                Json.object("success", false));
        }
        long count = unsent();
        boolean isMain = ApiRequest.MAIN_STATION.equals(request.getStation());
        if (count > 0 && !isMain && !request.isDayConfirmed()) {
            // The second computer asks its own cashier and then sends the request again
            throw new ApiException(409, "Please confirm.", Json.object("success", false, "unprinted", count));
        }
        if (count > 0 && isMain && !lock.unlocked(() -> confirmDayProcess.test(count))) {
            throw new ApiException(409, "Day process cancelled: hold (F5) or print the open bills first.", Json.object("success", false));
        }
        return transfer.exclusive(() -> {
            ApiResponse answer = server.send("POST", request.getPath(), request.getJson(), user.getToken(), ServerClient.LONG_TIMEOUT);
            supplierScreen.forgetAll();
            if (answer.isOk() && Json.isTrue(answer.getObject(), "success")) {
                sales.setHostedRows(user, List.of());
                // The held bills are in the history now
                db.transaction(() -> db.all("SELECT * FROM sales WHERE hosted_id IS NOT NULL").forEach(row -> sales.removeHeld(row, true)));
            }
            return answer;
        });
    }

    private static void attempt(Supplier<JsonNull> work) {
        try {
            work.get();
        } catch (ApiException e) {
            LOG.log(Level.FINE, "Not possible now", e);
        }
    }

    // ------------------------------------------------------------------ state

    @Override
    public long localCount() {
        return lock.locked(() -> db.count("SELECT count(*) AS n FROM sales"));
    }

    private long unsent() {
        return db.count("SELECT count(*) AS n FROM sales WHERE hosted_id IS NULL") + outbox.size();
    }

    @Override
    public long unsentCount() {
        return lock.locked(this::unsent);
    }

    /** True when no background work is running. */
    public boolean isIdle() {
        return jobs.isIdle();
    }

    @Override
    public void close() {
        jobs.close();
        lock.locked(() -> {
            db.close();
            return null;
        });
    }
}
