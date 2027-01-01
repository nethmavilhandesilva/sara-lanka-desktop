package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The content of a customer bill, ready to be laid out on paper. */
public class Bill {

    private final String number;
    private final String customer;
    private final double previousLoan;
    private final List<Line> lines;

    /** One line of the bill. */
    public static class Line {
        private final JsonObject sale;
        private double weight;
        private int packs;

        Line(JsonObject sale) {
            this.sale = sale;
            weight = Json.number(sale, "weight");
            packs = Json.integer(sale, "packs");
        }

        public String getItemName() {
            return Json.textOrEmpty(sale, "item_name");
        }

        public String getItemCode() {
            return Json.textOrEmpty(sale, "item_code");
        }

        public String getSupplier() {
            return Json.code(sale, "supplier_code");
        }

        public double getWeight() {
            return weight;
        }

        public int getPacks() {
            return packs;
        }

        public double getPrice() {
            return Json.number(sale, "price_per_kg");
        }

        public double getTotal() {
            return weight * getPrice();
        }
    }

    /** @param combine lines of the same supplier, item and price become one ("Bulk Printing") */
    public Bill(String number, String customer, double previousLoan, List<JsonObject> sales, boolean combine) {
        this.number = number;
        this.customer = customer;
        this.previousLoan = previousLoan;
        Map<String, Line> byKey = new LinkedHashMap<>();
        for (JsonObject sale : sales) {
            String key = combine
                ? Json.text(sale, "supplier_code") + "|" + Json.text(sale, "item_code") + "|" + Json.number(sale, "price_per_kg")
                : Json.text(sale, "id");
            Line line = new Line(sale);
            byKey.merge(key, line, (first, next) -> {
                first.weight += next.weight;
                first.packs += next.packs;
                return first;
            });
        }
        lines = new ArrayList<>(byKey.values());
    }

    public String getNumber() {
        return number;
    }

    public String getCustomer() {
        return customer;
    }

    public double getPreviousLoan() {
        return previousLoan;
    }

    public List<Line> getLines() {
        return lines;
    }

    public double getTotal() {
        return lines.stream().mapToDouble(Line::getTotal).sum();
    }

    public int getPacks() {
        return lines.stream().mapToInt(Line::getPacks).sum();
    }
}
