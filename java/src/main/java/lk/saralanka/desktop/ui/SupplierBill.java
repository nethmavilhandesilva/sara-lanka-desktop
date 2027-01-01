package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;
import lk.saralanka.desktop.data.ServerLists;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/** A supplier's bill and its totals. The lines are the records of the supplier screen. */
class SupplierBill {

    private final String supplier;
    private final List<JsonObject> lines;
    private final double advance;
    private final double paid;
    private final double previousLoan;

    /**
     * @param paid         paid to the supplier just now
     * @param previousLoan what the supplier owes the shop
     */
    SupplierBill(String supplier, List<JsonObject> lines, double advance, double paid, double previousLoan) {
        this.supplier = supplier;
        this.lines = lines;
        this.advance = advance;
        this.paid = paid;
        this.previousLoan = previousLoan;
    }

    String getSupplier() {
        return supplier;
    }

    List<JsonObject> getLines() {
        return lines;
    }

    double getAdvance() {
        return advance;
    }

    double getPaid() {
        return paid;
    }

    double getPreviousLoan() {
        return previousLoan;
    }

    // ------------------------------------------------------------------ amounts

    /** Sale value of a line: weight x selling price. */
    static double grossOf(JsonObject line) {
        return ServerLists.round(Json.number(line, "weight") * Json.number(line, "price_per_kg"), 2);
    }

    /** Commission taken from a line: its sale value minus what the supplier gets. */
    static double commissionOf(JsonObject line) {
        return Math.max(0, ServerLists.round(grossOf(line) - Json.number(line, "SupplierTotal"), 2));
    }

    private double sum(ToDoubleFunction<JsonObject> value) {
        return lines.stream().mapToDouble(value).sum();
    }

    double getWeight() {
        return sum(line -> Json.number(line, "weight"));
    }

    int getPacks() {
        return (int) sum(line -> Json.integer(line, "packs"));
    }

    double getGross() {
        return sum(SupplierBill::grossOf);
    }

    double getCommission() {
        return sum(SupplierBill::commissionOf);
    }

    /** What the supplier gets for the goods, without the commission. */
    double getSupplierTotal() {
        return sum(line -> Json.number(line, "SupplierTotal"));
    }

    double getToPay() {
        return getSupplierTotal() - advance - paid;
    }

    // ------------------------------------------------------------------ groups

    /** Weight and packs of every item, in the order of the bill. Each entry has item_name, weight and packs. */
    List<JsonObject> getItemTotals() {
        return merge(lines, line -> Json.textOrEmpty(line, "item_name"));
    }

    /** The lines for the printed bill. With "Bulk Printing", lines of the same customer, item and price become one. */
    List<JsonObject> getPrintedLines(boolean combine) {
        return combine ? merge(lines, line -> String.join("|", Json.code(line, "customer_code"), Json.textOrEmpty(line, "item_name"),
            String.valueOf(Json.number(line, "price_per_kg")), String.valueOf(Json.number(line, "SupplierPricePerKg")))) : lines;
    }

    private static List<JsonObject> merge(List<JsonObject> lines, Function<JsonObject, String> key) {
        Map<String, JsonObject> merged = new LinkedHashMap<>();
        for (JsonObject line : lines) {
            merged.merge(key.apply(line), line.deepCopy(), (first, next) -> {
                for (String field : List.of("weight", "packs", "SupplierTotal")) {
                    first.addProperty(field, Json.number(first, field) + Json.number(next, field));
                }
                return first;
            });
        }
        return new ArrayList<>(merged.values());
    }
}
