package lk.saralanka.desktop.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The lists of the supplier bill screen: hosted records and SQLite records together. */
public class SupplierScreen {

    /** Same list as SupplierController::GRAM_DEDUCTION_SUPPLIERS: their bills drop the grams of each weight. */
    private static final Set<String> GRAM_DEDUCTION_SUPPLIERS = Set.of("NVDS", "SANJ");

    private static final List<String> LINE_FIELDS = List.of("id", "supplier_code", "customer_code", "item_name", "weight", "price_per_kg",
        "commission_amount", "total", "packs", "bill_no", "SupplierTotal", "SupplierPricePerKg", "SupplierPackCost", "CustomerPackCost",
        "supplier_bill_printed", "supplier_bill_no", "loan_taken");
    /** Enough for all supplier bills of a day. */
    private static final int MAX_PARTS = 1000;

    private final ServerClient server;
    private final ServerLists lists;
    private final SaleStore sales;
    /** Parts of the screen as last sent by the server, by request. The oldest one is dropped first. */
    private final Map<String, Part> parts = new LinkedHashMap<>() {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Part> eldest) {
            return size() > MAX_PARTS;
        }
    };

    public SupplierScreen(ServerClient server, ServerLists lists, SaleStore sales) {
        this.server = server;
        this.lists = lists;
        this.sales = sales;
    }

    private static final class Part {
        private final String version;
        private final JsonObject data;

        Part(String version, JsonObject data) {
            this.version = version;
            this.data = data;
        }
    }

    /**
     * A bill as it was last read, without asking the server, so it can be shown at once; an empty answer when it was never read.
     * The screen must read it again before it prints.
     */
    public ApiResponse readKnown(Map<String, String> parameters, User user) {
        String supplier = parameters.getOrDefault("supplier", "");
        String bill = parameters.getOrDefault("bill", "");
        JsonObject out = new JsonObject();
        JsonObject part = data(billKey(supplier, bill, user));
        if (part != null) {
            out.add("bill", withOwnLines(part, supplier, bill, user));
        }
        return ApiResponse.ok(out);
    }

    /** The summary and/or the bill of one supplier. A part the screen already has is left out of the answer. */
    public ApiResponse read(Map<String, String> parameters, User user) {
        boolean withSummary = !"0".equals(parameters.get("summary"));
        String supplier = parameters.getOrDefault("supplier", "");
        String bill = parameters.getOrDefault("bill", "");
        String summaryKey = user.getId() + "|summary";
        String billKey = billKey(supplier, bill, user);
        try {
            ApiResponse answer = server.send("GET", "/suppliers/screen" + query(withSummary, supplier, bill, summaryKey, billKey), null, user.getToken(),
                ServerClient.READ_TIMEOUT);
            if (!answer.isOk()) {
                return answer;
            }
            remember(answer.getObject(), "summary", summaryKey);
            remember(answer.getObject(), "bill", billKey);
        } catch (OfflineException e) {
            // Without internet the SQLite records are still shown; a printed bill needs the server
            if (!bill.isEmpty() && !parts.containsKey(billKey)) {
                throw e;
            }
        }
        JsonObject out = new JsonObject();
        if (withSummary) {
            addPart(out, "summary", addOwnSuppliers(data(summaryKey), user), parameters);
        }
        if (!supplier.isEmpty()) {
            JsonObject part = data(billKey);
            if (part == null) {
                part = Json.object("details", new JsonArray(), "profile", lists.supplier(supplier), "loan", 0);
            }
            addPart(out, "bill", withOwnLines(part, supplier, bill, user), parameters);
        }
        return ApiResponse.ok(out);
    }

    /** The unprinted lines of this supplier got a bill number: what was read before is wrong now. */
    public void forgetUnprinted(String supplier, User user) {
        parts.remove(billKey(supplier, "", user));
    }

    /** After the day was closed. */
    public void forgetAll() {
        parts.clear();
    }

    private static String billKey(String supplier, String bill, User user) {
        return user.getId() + "|" + supplier + "|" + bill;
    }

    /** An unprinted bill also has the lines that are only in SQLite. */
    private JsonObject withOwnLines(JsonObject part, String supplier, String bill, User user) {
        if (!bill.isEmpty()) {
            return part;
        }
        JsonObject complete = part.deepCopy();
        complete.add("details", addOwnLines(Json.array(part, "details"), supplier, user));
        return complete;
    }

    private String query(boolean withSummary, String supplier, String bill, String summaryKey, String billKey) {
        StringBuilder query = new StringBuilder("?");
        if (!withSummary) {
            query.append("summary=0");
        } else if (parts.containsKey(summaryKey)) {
            query.append("summary_v=").append(parts.get(summaryKey).version);
        }
        if (!supplier.isEmpty()) {
            query.append("&supplier=").append(encode(supplier));
            if (!bill.isEmpty()) {
                query.append("&bill=").append(encode(bill));
            }
            if (parts.containsKey(billKey)) {
                query.append("&bill_v=").append(parts.get(billKey).version);
            }
        }
        return query.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private void remember(JsonObject answer, String name, String key) {
        JsonObject data = Json.child(answer, name);
        if (data != null) {
            parts.put(key, new Part(Json.textOrEmpty(answer, name + "_v"), data));
        }
    }

    private JsonObject data(String key) {
        Part part = parts.get(key);
        return part == null ? null : part.data;
    }

    private static void addPart(JsonObject out, String name, JsonObject data, Map<String, String> parameters) {
        String version = Integer.toHexString(Json.write(data).hashCode()) + "-" + Json.write(data).length();
        out.addProperty(name + "_v", version);
        if (!version.equals(parameters.get(name + "_v"))) {
            out.add(name, data);
        }
    }

    /** Adds suppliers that have unprinted lines only in SQLite. */
    public JsonObject addOwnSuppliers(JsonObject summary, User user) {
        JsonArray unprinted = Json.array(summary, "unprinted").deepCopy();
        Set<String> listed = new HashSet<>();
        Json.objects(unprinted).forEach(supplier -> listed.add(Json.code(supplier, "supplier_code")));
        for (JsonObject row : sales.allRows(user)) {
            if (!isSupplierBillPrinted(row) && listed.add(Json.code(row, "supplier_code"))) {
                unprinted.add(Json.object("supplier_code", Json.text(row, "supplier_code")));
            }
        }
        return Json.object("printed", Json.array(summary, "printed"), "unprinted", unprinted);
    }

    /** The supplier's hosted lines without the ones that are also here or were deleted here, followed by the SQLite lines. */
    public JsonArray addOwnLines(JsonArray details, String supplierCode, User user) {
        Set<Long> hidden = sales.hiddenIds(new User("", "", "", null));
        JsonArray lines = new JsonArray();
        for (JsonElement line : details) {
            if (!hidden.contains(Json.id(line.getAsJsonObject()))) {
                lines.add(line);
            }
        }
        for (JsonObject row : sales.allRows(user)) {
            if (!isSupplierBillPrinted(row) && Json.code(row, "supplier_code").equals(Json.code(supplierCode))) {
                lines.add(toLine(row, user));
            }
        }
        return lines;
    }

    private static boolean isSupplierBillPrinted(JsonObject row) {
        return "Y".equals(Json.text(row, "supplier_bill_printed"));
    }

    private JsonObject toLine(JsonObject row, User user) {
        JsonObject sale = sales.toSale(row, user);
        JsonObject line = new JsonObject();
        LINE_FIELDS.forEach(field -> line.add(field, sale.has(field) ? sale.get(field) : JsonNull.INSTANCE));
        line.addProperty("Date", LocalDate.ofInstant(Instant.parse(Json.text(row, "created_at")), ZoneId.systemDefault()).toString());
        if (GRAM_DEDUCTION_SUPPLIERS.contains(Json.code(row, "supplier_code"))) {
            double weight = Math.floor(Json.number(row, "weight"));
            line.addProperty("weight", weight);
            line.addProperty("SupplierTotal", ServerLists.round(weight * Json.number(row, "SupplierPricePerKg"), 2));
        }
        return line;
    }
}
