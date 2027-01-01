package lk.saralanka.desktop.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The bill lines: those in SQLite, and the last list of hosted ones. */
public class SaleStore {

    private static final long HIDE_DELETED_MILLIS = 60_000;
    private static final DateTimeFormatter ENTRY_TIME = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH).withZone(ZoneId.of("Asia/Colombo"));

    /** Columns that are only for the bookkeeping of this program. */
    private static final List<String> OWN_COLUMNS = List.of("upload_key", "sent", "sent_at", "sent_after_id", "sent_by", "station", "credit_set",
        "hosted_id", "hosted_by", "synced_at", "retry_at");
    private static final List<String> NUMBER_FIELDS = List.of("weight", "price_per_kg", "total", "packs", "commission_amount", "SupplierPricePerKg",
        "SupplierTotal", "given_amount", "pack_due", "CustomerPackCost", "CustomerPackLabour", "SupplierPackCost", "SupplierWeight");

    private final LocalDb db;
    private final ServerLists lists;
    private final Outbox outbox;
    /** User id -> hosted id -> record, as last sent by the server. */
    private final Map<String, Map<Long, JsonObject>> hosted = new HashMap<>();

    public SaleStore(LocalDb db, ServerLists lists, Outbox outbox) {
        this.db = db;
        this.lists = lists;
        this.outbox = outbox;
    }

    // ------------------------------------------------------------------ SQLite records

    /** Returns the SQLite record, or null. */
    public JsonObject row(long id) {
        return db.get("SELECT * FROM sales WHERE id = ?", id);
    }

    /** SQLite records this login may see. */
    public List<JsonObject> allRows(User user) {
        return user.seesOnlyOwnRecords()
            ? db.all("SELECT * FROM sales WHERE UniqueCode = ? ORDER BY id", user.getId())
            : db.all("SELECT * FROM sales ORDER BY id");
    }

    /** The same without the bills that are being typed on the other computer. */
    public List<JsonObject> rows(User user) {
        return allRows(user).stream()
            .filter(row -> Json.text(row, "bill_printed") != null || user.getStation().equals(Json.text(row, "station")))
            .collect(Collectors.toList());
    }

    public void update(long id, JsonObject changes) {
        update(db, id, changes);
    }

    static void update(LocalDb db, long id, JsonObject changes) {
        List<String> names = new ArrayList<>(changes.keySet());
        List<Object> values = names.stream().map(name -> sqlValue(changes.get(name))).collect(Collectors.toCollection(ArrayList::new));
        values.add(Instant.now().toString());
        values.add(id);
        String assignments = names.stream().map(name -> name + " = ?, ").collect(Collectors.joining());
        db.run("UPDATE sales SET " + assignments + "updated_at = ? WHERE id = ?", values.toArray());
    }

    private static Object sqlValue(JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (value.isJsonPrimitive()) {
            return value.getAsJsonPrimitive().isNumber() ? (Object) value.getAsDouble() : value.getAsString();
        }
        return Json.write(value);
    }

    /** Returns what is wrong with the line, or null. */
    public String validate(JsonObject line) {
        for (String field : List.of("supplier_code", "customer_code", "item_code", "item_name")) {
            if (Json.textOrEmpty(line, field).trim().isEmpty()) {
                return "The " + field.replace('_', ' ') + " field is required.";
            }
        }
        for (String field : List.of("weight", "price_per_kg", "total", "packs")) {
            if (!Json.isNumeric(line, field)) {
                return "The " + field.replace('_', ' ') + " field must be a number.";
            }
        }
        if (!Json.isNull(line, "given_amount") && !Json.isNumeric(line, "given_amount")) {
            return "The given amount field must be a number.";
        }
        return lists.item(Json.text(line, "item_code")) == null ? "The selected item code is invalid." : null;
    }

    /** Saves a new line in SQLite, with the same rules as SalesEntryController::saveSaleLine. */
    public JsonObject saveLine(JsonObject line, User user) {
        String customer = Json.code(line, "customer_code");
        String supplier = Json.textOrEmpty(line, "supplier_code").trim();
        String item = Json.text(line, "item_code");
        int packs = Json.integer(line, "packs");
        double price = Json.number(line, "price_per_kg");
        double weight = ServerLists.clean(Json.number(line, "weight") - lists.bagWeight(item) * packs);
        JsonObject entry = Json.object("time", ENTRY_TIME.format(Instant.now()), "weight", Json.number(line, "weight"), "packs", packs);

        if (price == 0) {
            JsonObject open = openUnpricedLine(customer, item, supplier, user);
            if (open != null) {
                return addToUnpricedLine(open, weight, packs, entry);
            }
        }
        String now = Instant.now().toString();
        String businessDate = lists.businessDate();
        JsonArray history = new JsonArray();
        history.add(entry);
        JsonObject fields = Json.object(
            "customer_code", customer, "customer_name", emptyToNull(Json.text(line, "customer_name")), "supplier_code", supplier,
            "item_code", item, "item_name", Json.text(line, "item_name"), "weight", weight, "price_per_kg", price, "packs", packs,
            "bill_printed", "N".equals(Json.text(line, "bill_printed")) ? "N" : null,
            "given_amount", Json.isNumeric(line, "given_amount") ? Json.number(line, "given_amount") : null,
            "breakdown_history", history, "Date", businessDate != null ? businessDate : LocalDate.now().toString(), "UniqueCode", user.getId(),
            "created_at", now, "updated_at", now, "upload_key", UUID.randomUUID().toString(), "station", user.getStation());
        Json.merge(fields, lists.amounts(weight, price, supplier));

        String names = String.join(", ", fields.keySet());
        String marks = fields.keySet().stream().map(name -> "?").collect(Collectors.joining(", "));
        db.run("INSERT INTO sales(" + names + ") VALUES (" + marks + ")", fields.entrySet().stream().map(field -> sqlValue(field.getValue())).toArray());
        return row(db.lastInsertId());
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private JsonObject openUnpricedLine(String customer, String item, String supplier, User user) {
        return db.get("SELECT * FROM sales WHERE upper(customer_code) = ? AND upper(item_code) = ? AND upper(supplier_code) = ?"
            + " AND price_per_kg = 0 AND Processed = 'N' AND sent = 0 AND UniqueCode = ? AND station = ? ORDER BY id DESC LIMIT 1",
            customer, Json.code(item), Json.code(supplier), user.getId(), user.getStation());
    }

    /** An unpriced line is added to the customer's open unpriced record of the same item and supplier. */
    private JsonObject addToUnpricedLine(JsonObject open, double weight, int packs, JsonObject entry) {
        JsonArray history = history(open);
        history.add(entry);
        update(Json.id(open), Json.object("weight", ServerLists.clean(Json.number(open, "weight") + weight), "packs", Json.integer(open, "packs") + packs,
            "total", 0, "SupplierTotal", 0, "profit", 0, "breakdown_history", history));
        queueEdit(row(Json.id(open)));
        return row(Json.id(open));
    }

    private static JsonArray history(JsonObject row) {
        JsonElement history = Json.parse(Json.textOrEmpty(row, "breakdown_history").isEmpty() ? "[]" : Json.text(row, "breakdown_history"));
        return history != null && history.isJsonArray() ? history.getAsJsonArray() : new JsonArray();
    }

    /** Gives this customer's other SQLite lines of the item the new price. Lines being sent keep theirs. */
    public List<Long> changeRelatedPrice(JsonObject line, double price, User user, long exceptId) {
        List<Long> changed = new ArrayList<>();
        for (JsonObject row : db.all("SELECT * FROM sales WHERE upper(customer_code) = ? AND upper(item_code) = ? AND upper(supplier_code) = ?"
            + " AND id <> ? AND sent = 0", Json.code(line, "customer_code"), Json.code(line, "item_code"), Json.code(line, "supplier_code"), exceptId)) {
            if (Json.text(row, "bill_printed") == null && !user.getStation().equals(Json.text(row, "station"))) {
                continue; // being typed on the other computer
            }
            JsonObject changes = Json.object("item_name", Json.text(line, "item_name"), "price_per_kg", price, "updated", "Y");
            update(Json.id(row), Json.merge(changes, lists.amounts(Json.number(row, "weight"), price, Json.text(row, "supplier_code"))));
            changed.add(Json.id(row));
        }
        return changed;
    }

    /** Gives records another supplier and/or customer. An empty code leaves that one as it is. */
    public void move(List<JsonObject> rows, String supplierCode, String customerCode) {
        String newSupplier = emptyToNull(Json.code(supplierCode));
        String newCustomer = emptyToNull(Json.code(customerCode));
        for (JsonObject row : rows) {
            String supplier = newSupplier != null ? newSupplier : Json.text(row, "supplier_code");
            JsonObject changes = Json.object("supplier_code", supplier);
            if (newCustomer != null) {
                changes.addProperty("customer_code", newCustomer);
            }
            update(Json.id(row), Json.merge(changes, lists.amounts(Json.number(row, "weight"), Json.number(row, "price_per_kg"), supplier)));
        }
        List<Long> hostedIds = hostedIds(rows);
        if (!hostedIds.isEmpty()) {
            JsonObject body = Json.object("transaction_ids", hostedIds);
            if (newSupplier != null) {
                body.addProperty("supplier_code", newSupplier);
            }
            if (newCustomer != null) {
                body.addProperty("customer_code", newCustomer);
            }
            outbox.add("PUT", "/sales/bulk-update-supplier", body, hostedIds);
        }
    }

    // ------------------------------------------------------------------ changes of held lines, for the hosted database

    public static List<Long> hostedIds(Collection<JsonObject> rows) {
        return rows.stream().filter(SaleStore::isHeldThere).map(SaleStore::hostedId).collect(Collectors.toList());
    }

    public static boolean isHeldThere(JsonObject row) {
        return !Json.isNull(row, "hosted_id");
    }

    public static long hostedId(JsonObject row) {
        return (long) Json.number(row, "hosted_id");
    }

    /** The values of a line as the edit request of the server expects them. */
    public static JsonObject toEdit(JsonObject row, String billPrinted) {
        JsonObject edit = new JsonObject();
        for (String field : List.of("customer_code", "customer_name", "supplier_code", "item_code", "item_name", "weight", "price_per_kg", "packs",
            "total", "given_amount")) {
            edit.add(field, row.get(field));
        }
        edit.add("bill_printed", Json.element(billPrinted));
        return edit;
    }

    public void queueEdit(JsonObject row) {
        queueEdit(row, false, isHeldThere(row) ? List.of(hostedId(row)) : List.of());
    }

    /**
     * The present values of a held line go to its hosted record.
     *
     * @param withRelated the server also gives the price to the customer's other lines of the item
     * @param ids         every hosted record this changes
     */
    public void queueEdit(JsonObject row, boolean withRelated, List<Long> ids) {
        if (!isHeldThere(row)) {
            return;
        }
        JsonObject edit = toEdit(row, Json.text(row, "bill_printed"));
        edit.addProperty("update_related_price", withRelated);
        outbox.add("PUT", "/sales/" + hostedId(row), edit, ids);
    }

    public void queueGivenAmount(JsonObject row) {
        queueGivenAmount(row, hostedId(row));
    }

    public void queueGivenAmount(JsonObject row, long hostedId) {
        outbox.add("PUT", "/sales/" + hostedId + "/given-amount",
            Json.object("given_amount", row.get("given_amount"), "credit_transaction", row.get("credit_transaction")), List.of(hostedId));
    }

    // ------------------------------------------------------------------ hosted records

    public Map<Long, JsonObject> hostedRows(User user) {
        return hosted.computeIfAbsent(user.getId(), id -> {
            JsonElement copy = lists.readCopy("sales:" + id);
            return byId(copy != null && copy.isJsonArray() ? Json.objects(copy.getAsJsonArray()) : List.of());
        });
    }

    public void setHostedRows(User user, Collection<JsonObject> sales) {
        hosted.put(user.getId(), byId(sales));
        lists.saveCopy("sales:" + user.getId(), Json.element(sales));
    }

    private static Map<Long, JsonObject> byId(Collection<JsonObject> sales) {
        Map<Long, JsonObject> map = new LinkedHashMap<>();
        sales.forEach(sale -> map.put(Json.id(sale), sale));
        return map;
    }

    /** Hosted records that are not listed: twins of SQLite lines, lines deleted here, and a bill being typed on the other computer. */
    public Set<Long> hiddenIds(User user) {
        Set<Long> hidden = new HashSet<>();
        for (JsonObject sale : hostedRows(user).values()) {
            if (Json.text(sale, "bill_printed") == null
                && db.get("SELECT 1 AS found FROM moved WHERE hosted_id = ? AND station <> ?", Json.id(sale), user.getStation()) != null) {
                hidden.add(Json.id(sale));
            }
        }
        db.all("SELECT hosted_id FROM sales WHERE hosted_id IS NOT NULL").forEach(row -> hidden.add(hostedId(row)));
        hidden.addAll(outbox.deletedIds(HIDE_DELETED_MILLIS));
        return hidden;
    }

    public List<JsonObject> visibleHosted(User user, Collection<JsonObject> sales) {
        Set<Long> hidden = hiddenIds(user);
        return sales.stream().filter(sale -> !hidden.contains(Json.id(sale))).collect(Collectors.toList());
    }

    /**
     * The server's list was just read: what was changed there is changed in the held lines here.
     *
     * @param since when the list was asked for; lines changed later keep their values
     */
    public void followHosted(User user, long since) {
        Set<Long> waiting = outbox.waitingIds();
        Map<Long, JsonObject> sales = hostedRows(user);
        db.transaction(() -> {
            for (JsonObject row : db.all("SELECT * FROM sales WHERE hosted_id IS NOT NULL")) {
                boolean inThisList = !user.seesOnlyOwnRecords() || user.getId().equals(Json.text(row, "hosted_by"));
                if (!inThisList || Json.number(row, "synced_at") >= since || waiting.contains(hostedId(row))) {
                    continue;
                }
                JsonObject sale = sales.get(hostedId(row));
                if (sale == null || isPrinted(sale)) {
                    removeHeld(row, sale == null);
                } else {
                    takeOver(row, sale);
                }
            }
        });
    }

    public static boolean isPrinted(JsonObject sale) {
        return "Y".equals(Json.text(sale, "bill_printed"));
    }

    /** Removes a held line from SQLite; it is (or was) a hosted record. */
    public void removeHeld(JsonObject row, boolean keepCopy) {
        if (keepCopy) {
            db.run("INSERT INTO removed(line, at) VALUES (?, ?)", Json.write(row), System.currentTimeMillis());
        }
        removeMoved(row, hostedId(row));
    }

    public void removeMoved(JsonObject row, long hostedId) {
        db.run("INSERT OR REPLACE INTO moved(local_id, hosted_id, at, station) VALUES (?, ?, ?, ?)",
            Json.id(row), hostedId, System.currentTimeMillis(), Json.text(row, "station"));
        db.run("DELETE FROM sales WHERE id = ?", Json.id(row));
    }

    /** Gives a held line the values of its hosted record, when they differ. */
    public void takeOver(JsonObject row, JsonObject sale) {
        JsonObject changes = new JsonObject();
        for (String field : List.of("customer_code", "customer_name", "supplier_code", "item_code", "item_name", "supplier_bill_printed",
            "supplier_bill_no", "credit_transaction")) {
            String there = Json.text(sale, field);
            boolean unknown = there == null && field.equals("credit_transaction");
            if (!unknown && !java.util.Objects.equals(there, Json.text(row, field))) {
                changes.add(field, Json.element(there));
            }
        }
        for (String field : List.of("weight", "price_per_kg", "packs", "given_amount")) {
            boolean sameNull = Json.isNull(sale, field) == Json.isNull(row, field);
            if (!sameNull || Math.abs(Json.number(sale, field) - Json.number(row, field)) >= 0.001) {
                changes.add(field, Json.isNull(sale, field) ? Json.element(null) : Json.element(Json.number(sale, field)));
            }
        }
        if (changes.size() == 0) {
            return;
        }
        JsonObject next = Json.merge(row.deepCopy(), changes);
        update(Json.id(row), Json.merge(changes, lists.amounts(Json.number(next, "weight"), Json.number(next, "price_per_kg"), Json.text(next, "supplier_code"))));
    }

    // ------------------------------------------------------------------ ids and answers of the screens

    /** A SQLite record in the shape in which the server sends its records. */
    public JsonObject toSale(JsonObject row, User user) {
        JsonObject sale = row.deepCopy();
        OWN_COLUMNS.forEach(sale::remove);
        Json.merge(sale, Json.object("breakdown_history", history(row), "pack_due", 0, "CustomerPackCost", 0, "CustomerPackLabour", 0,
            "SupplierPackCost", 0, "SupplierWeight", row.get("weight"), "loan_amount", null, "loan_taken", null));
        // The server sends decimal columns as text ("100.00"): do the same, so equal prices compare equal
        Map<Long, JsonObject> examples = hostedRows(user);
        if (!examples.isEmpty()) {
            JsonObject example = examples.values().iterator().next();
            for (String field : NUMBER_FIELDS) {
                if (isText(example, field) && !Json.isNull(sale, field)) {
                    String text = Json.text(example, field);
                    int decimals = text.contains(".") ? text.length() - text.indexOf('.') - 1 : 0;
                    sale.addProperty(field, String.format(Locale.ROOT, "%." + decimals + "f", Json.number(sale, field)));
                }
            }
        }
        return sale;
    }

    private static boolean isText(JsonObject object, String field) {
        return !Json.isNull(object, field) && object.get(field).isJsonPrimitive() && object.get(field).getAsJsonPrimitive().isString();
    }

    public JsonArray toSales(Collection<JsonObject> rows, User user) {
        JsonArray sales = new JsonArray();
        rows.forEach(row -> sales.add(toSale(row, user)));
        return sales;
    }

    /** Sorts ids of the screens into SQLite records and hosted ids. Ids of lines that were moved meanwhile are translated. */
    public Selection select(Collection<Long> ids) {
        Selection selection = new Selection();
        for (long id : new LinkedHashSet<>(ids)) {
            if (id <= LocalDb.LOCAL_ID_BASE) {
                if (id > 0) {
                    selection.hosted.add(id);
                }
                continue;
            }
            JsonObject row = row(id);
            Long movedTo = row == null ? movedTo(id) : null;
            if (row != null) {
                selection.local.add(row);
            } else if (movedTo != null) {
                selection.hosted.add(movedTo);
            }
        }
        return selection;
    }

    /** The hosted id of a line that was moved, or null. */
    public Long movedTo(long localId) {
        JsonObject moved = db.get("SELECT hosted_id FROM moved WHERE local_id = ?", localId);
        return moved == null ? null : hostedId(moved);
    }

    /** Lines a screen has chosen, by the place where they are. */
    public static class Selection {
        private final List<JsonObject> local = new ArrayList<>();
        private final Set<Long> hosted = new LinkedHashSet<>();

        public List<JsonObject> getLocal() {
            return local;
        }

        public Set<Long> getHosted() {
            return hosted;
        }

        public boolean isEmpty() {
            return local.isEmpty() && hosted.isEmpty();
        }
    }
}
