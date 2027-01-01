package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.data.ApiResponse;
import lk.saralanka.desktop.data.Json;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/** All open sales, and which bill is on the screen. Used on the JavaFX thread only. */
class SalesModel {

    private static final Logger LOG = Logger.getLogger(SalesModel.class.getName());
    private static final long FULL_REFRESH_MILLIS = 10 * 60_000;

    private final Session session;
    private final Runnable whenChanged;
    private List<JsonObject> sales = new ArrayList<>();
    /** Lines of bills that are on their way to the printer: no longer on the screen. */
    private final Set<Long> printing = new HashSet<>();
    private String printedKey;
    private String unprintedCustomer;

    private String asOf;
    private long lastFullRefresh;
    private boolean refreshing;
    /** Counts the changes made here. A list that was asked for before a change is older than the screen and is dropped. */
    private int version;

    SalesModel(Session session, Runnable whenChanged) {
        this.session = session;
        this.whenChanged = whenChanged;
    }

    // ------------------------------------------------------------------ lists

    List<JsonObject> getSales() {
        return sales;
    }

    Set<Long> getPrinting() {
        return printing;
    }

    private static String status(JsonObject sale) {
        return Json.textOrEmpty(sale, "bill_printed");
    }

    private boolean isOnScreen(JsonObject sale) {
        if (printing.contains(Json.id(sale))) {
            return false;
        }
        switch (status(sale)) {
            case "Y":
                return printedKey != null && printedKey.equals(Json.text(sale, "customer_code") + "-" + Json.text(sale, "bill_no"));
            case "N":
                return unprintedCustomer != null && unprintedCustomer.equals(Json.text(sale, "customer_code"));
            default:
                return true; // the bill being typed
        }
    }

    /** The lines on the screen, the newest first. */
    List<JsonObject> getBill() {
        List<JsonObject> bill = sales.stream().filter(this::isOnScreen).collect(Collectors.toList());
        Collections.reverse(bill);
        return bill;
    }

    /** Lines that F5 holds: everything that is neither printed nor being printed. */
    List<JsonObject> getUnprinted() {
        return sales.stream().filter(sale -> !"Y".equals(status(sale)) && !printing.contains(Json.id(sale))).collect(Collectors.toList());
    }

    boolean isNextBillStarted() {
        return sales.stream().anyMatch(sale -> status(sale).isEmpty() && !printing.contains(Json.id(sale)));
    }

    boolean hasUnprinted(String customerCode) {
        return getUnprinted().stream().anyMatch(sale -> Json.textOrEmpty(sale, "customer_code").equals(customerCode));
    }

    // ------------------------------------------------------------------ the bill on the screen

    String getPrintedKey() {
        return printedKey;
    }

    String getUnprintedCustomer() {
        return unprintedCustomer;
    }

    /** The number of the printed bill on the screen, or an empty text. Customer codes can contain dashes themselves. */
    String getBillNo() {
        return printedKey == null ? "" : printedKey.substring(printedKey.lastIndexOf('-') + 1);
    }

    void select(String newPrintedKey, String newUnprintedCustomer) {
        printedKey = newPrintedKey;
        unprintedCustomer = newUnprintedCustomer;
        whenChanged.run();
    }

    // ------------------------------------------------------------------ changes

    private void set(List<JsonObject> next) {
        sales = next;
        whenChanged.run();
    }

    /** Puts saved records in the place of the old ones, or at the end when they are new. */
    void put(Collection<JsonObject> saved) {
        version++;
        Map<Long, JsonObject> byId = new HashMap<>();
        List<JsonObject> next = new ArrayList<>();
        saved.forEach(sale -> byId.put(Json.id(sale), sale));
        for (JsonObject sale : sales) {
            JsonObject changed = byId.remove(Json.id(sale));
            next.add(changed == null ? sale : changed);
        }
        saved.stream().filter(sale -> byId.containsKey(Json.id(sale))).forEach(next::add);
        set(next);
    }

    /** Changes one field of these lines. */
    void mark(Collection<Long> ids, String field, String value) {
        put(sales.stream().filter(sale -> ids.contains(Json.id(sale))).map(sale -> Json.merge(sale.deepCopy(), Json.object(field, value)))
            .collect(Collectors.toList()));
    }

    void remove(long id) {
        version++;
        set(sales.stream().filter(sale -> Json.id(sale) != id).collect(Collectors.toList()));
    }

    void setPrinting(Collection<Long> ids, boolean isPrinting) {
        version++;
        if (isPrinting) {
            printing.addAll(ids);
        } else {
            printing.removeAll(ids);
        }
        whenChanged.run();
    }

    // ------------------------------------------------------------------ refresh

    /** Asks for what changed on other computers. Skipped while a bill is being printed. */
    void refresh() {
        if (refreshing || !printing.isEmpty()) {
            return;
        }
        refreshing = true;
        int versionBefore = version;
        boolean full = asOf == null || System.currentTimeMillis() - lastFullRefresh > FULL_REFRESH_MILLIS;
        String address = full ? "/sales" : "/sales/changes?since=" + URLEncoder.encode(asOf, StandardCharsets.UTF_8);
        session.run(() -> session.request("GET", address, null), answer -> {
            refreshing = false;
            if (version == versionBefore && printing.isEmpty()) {
                show(answer, full);
            }
        }, error -> {
            refreshing = false;
            LOG.log(Level.FINE, "Not refreshed", error);
        });
    }

    private void show(ApiResponse answer, boolean full) {
        JsonObject data = answer.getObject();
        if (full) {
            lastFullRefresh = System.currentTimeMillis();
            asOf = Json.text(data, "as_of");
            set(Json.objects(data, "sales"));
            return;
        }
        Map<Long, JsonObject> byId = new TreeMap<>();
        sales.forEach(sale -> byId.put(Json.id(sale), sale));
        Json.objects(data, "changed").forEach(sale -> byId.put(Json.id(sale), sale));
        Set<Long> open = new TreeSet<>(Json.ids(Json.array(data, "ids")));
        if (!byId.keySet().containsAll(open)) {
            asOf = null; // a record is not known here: read the complete list
            refresh();
            return;
        }
        byId.keySet().retainAll(open);
        asOf = Json.text(data, "as_of");
        List<JsonObject> next = new ArrayList<>(byId.values());
        if (!next.equals(sales)) {
            set(next);
        }
    }
}
