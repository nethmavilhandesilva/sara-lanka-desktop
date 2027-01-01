package lk.saralanka.desktop.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Copies of the server's lists (items, suppliers, commissions, ...), so bills can be entered without internet,
 * and the amounts that are calculated from them.
 */
public class ServerLists {

    public static final String ITEMS = "/items";
    public static final String COMMISSIONS = "/supplier-commissions";
    public static final String SETTINGS = "/settings";
    public static final String SUPPLIERS = "/suppliers";

    private static final Set<String> CACHED = Set.of("/customers", ITEMS, SUPPLIERS, SETTINGS, COMMISSIONS);
    private static final Duration ANY_AGE = Duration.ofDays(36500);
    private static final Duration REFRESH_AGE = Duration.ofMinutes(3);
    private static final Duration QUICK_TIMEOUT = Duration.ofSeconds(4);

    private final LocalDb db;
    private final ServerClient server;
    private final BackgroundJobs jobs;
    private final AtomicBoolean refreshing = new AtomicBoolean();

    public ServerLists(LocalDb db, ServerClient server, BackgroundJobs jobs) {
        this.db = db;
        this.server = server;
        this.jobs = jobs;
    }

    public static boolean isCached(String path) {
        return CACHED.contains(path);
    }

    // ------------------------------------------------------------------ copies

    /** Returns the saved copy, or null. */
    public JsonElement readCopy(String key) {
        JsonObject row = db.get("SELECT value FROM cache WHERE key = ?", key);
        return row == null ? null : Json.parse(Json.text(row, "value"));
    }

    public void saveCopy(String key, JsonElement value) {
        db.run("INSERT OR REPLACE INTO cache(key, value, at) VALUES (?, ?, ?)", key, Json.write(value), System.currentTimeMillis());
    }

    /** Reads a list from the server and saves a copy of it. */
    public ApiResponse fetch(String path, String token, Duration timeout) {
        ApiResponse answer = server.send("GET", path, null, token, timeout);
        if (answer.isOk()) {
            JsonElement before = readCopy(path);
            saveCopy(path, answer.getData());
            if (path.equals(COMMISSIONS) && !answer.getData().equals(before)) {
                recalculateCommissions();
            }
        }
        return answer;
    }

    /** The list from the server, or its copy when the server does not answer. */
    public ApiResponse fetchOrCopy(String path, String token) {
        try {
            return fetch(path, token, ServerClient.READ_TIMEOUT);
        } catch (OfflineException e) {
            JsonElement copy = readCopy(path);
            if (copy == null) {
                throw e;
            }
            return ApiResponse.ok(copy);
        }
    }

    /** Makes sure the list is here and not older than maxAge. An old copy is used when the server is away. */
    public void ensure(String path, String token, Duration maxAge) {
        JsonObject copy = db.get("SELECT at FROM cache WHERE key = ?", path);
        if (copy != null && System.currentTimeMillis() - Json.number(copy, "at") < maxAge.toMillis()) {
            return;
        }
        try {
            fetch(path, token, copy == null ? ServerClient.READ_TIMEOUT : QUICK_TIMEOUT);
        } catch (OfflineException e) {
            if (copy == null) {
                throw e;
            }
        }
    }

    /** The lists that are needed to save a line. */
    public void ensureForSaving(String token) {
        ensure(ITEMS, token, ANY_AGE);
        ensure(COMMISSIONS, token, ANY_AGE);
        try {
            ensure(SETTINGS, token, ANY_AGE);
        } catch (OfflineException e) {
            // Only the business date comes from the settings; today is used instead
        }
    }

    public void refreshInBackground(String token) {
        if (!refreshing.compareAndSet(false, true)) {
            return;
        }
        jobs.start(() -> {
            try {
                for (String path : List.of(ITEMS, COMMISSIONS, SETTINGS)) {
                    ensure(path, token, REFRESH_AGE);
                }
            } finally {
                refreshing.set(false);
            }
        });
    }

    private List<JsonObject> list(String path) {
        JsonElement copy = readCopy(path);
        if (copy == null) {
            return new ArrayList<>();
        }
        return Json.objects(copy.isJsonArray() ? copy.getAsJsonArray() : copy.isJsonObject() ? Json.array(copy.getAsJsonObject(), "data") : new JsonArray());
    }

    private JsonObject find(String path, String field, String code) {
        return list(path).stream().filter(entry -> Json.code(entry, field).equals(Json.code(code))).findFirst().orElse(null);
    }

    /** Returns the item with this code, or null. */
    public JsonObject item(String code) {
        return find(ITEMS, "no", code);
    }

    /** Returns the supplier with this code, or null. */
    public JsonObject supplier(String code) {
        return find(SUPPLIERS, "code", code);
    }

    /** The weight of one empty bag of the item. */
    public double bagWeight(String itemCode) {
        return Json.number(item(itemCode), "bag_real_price");
    }

    /** The business date of the settings, or null. */
    public String businessDate() {
        JsonElement settings = readCopy(SETTINGS);
        return settings != null && settings.isJsonObject() ? Json.text(settings.getAsJsonObject(), "value") : null;
    }

    // ------------------------------------------------------------------ amounts (same as the Laravel models)

    private double commission(String supplierCode, double price) {
        JsonObject setting = price > 0 ? find(COMMISSIONS, "supplier_code", supplierCode) : null;
        if (setting == null) {
            return 0;
        }
        double value = Json.number(setting, "commission_value");
        double commission = "S".equals(Json.text(setting, "commission_type")) ? price * value / 100 : value;
        return round(Math.min(commission, price), 2);
    }

    /** Total, commission and supplier figures that follow from weight, price and supplier. */
    public JsonObject amounts(double weight, double price, String supplierCode) {
        double commission = commission(supplierCode, price);
        double supplierPrice = clean(Math.abs(price - commission));
        double total = clean(weight * price);
        double supplierTotal = clean(weight * supplierPrice);
        return Json.object("total", total, "commission_amount", commission, "SupplierPricePerKg", supplierPrice,
            "SupplierTotal", supplierTotal, "profit", clean(total - supplierTotal));
    }

    private void recalculateCommissions() {
        db.transaction(() -> {
            for (JsonObject row : db.all("SELECT * FROM sales")) {
                JsonObject amounts = amounts(Json.number(row, "weight"), Json.number(row, "price_per_kg"), Json.text(row, "supplier_code"));
                if (Json.number(amounts, "commission_amount") != Json.number(row, "commission_amount")) {
                    SaleStore.update(db, Json.id(row), amounts);
                }
            }
        });
    }

    /** Removes calculation noise such as 12.299999999999999. */
    public static double clean(double value) {
        return round(value, 6);
    }

    public static double round(double value, int decimals) {
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
    }
}
