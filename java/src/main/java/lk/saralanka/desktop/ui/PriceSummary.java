package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.ComboBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Today's sales added up for every item and price. For one supplier or item, also the commission and what is left. */
class PriceSummary extends ReportScreen {

    private final ComboBox<Choice> supplier = choices(Texts.tr("-- සියලුම --"));
    private final ComboBox<Choice> item = choices(Texts.tr("-- සියලුම --"));
    private List<JsonObject> sales = List.of();
    private String date = "";

    PriceSummary(Session session, Settings settings) {
        super(session, settings, Texts.tr("මිල එකතුව"));
        addFilter(Texts.tr("සැපයුම්කරු කේතය"), supplier);
        addFilter(Texts.tr("භාණ්ඩ කේතය"), item);
        supplier.setOnAction(event -> showSummary());
        item.setOnAction(event -> showSummary());
    }

    @Override
    public void start() {
        getSession().run(() -> Json.object("sales", Json.array(getSession().request("GET", "/sales", null).getObject(), "sales"), "date", businessDate()), data -> {
            sales = Json.objects(data, "sales");
            date = Json.textOrEmpty(data, "date");
            sales.stream().map(sale -> Json.code(sale, "supplier_code")).filter(code -> !code.isEmpty()).distinct().sorted()
                .forEach(code -> supplier.getItems().add(new Choice(code, code)));
            Map<String, String> items = new TreeMap<>();
            sales.forEach(sale -> items.putIfAbsent(Json.code(sale, "item_code"), Json.textOrEmpty(sale, "item_name")));
            items.forEach((code, name) -> item.getItems().add(new Choice(code, code + " - " + name)));
            showSummary();
        }, this::failed);
    }

    private void showSummary() {
        show(build(sales, codeOf(supplier), codeOf(item), date));
    }

    /** All lines of one item with the same price. */
    private static final class Group {
        private final String name;
        private final double price;
        private int packs;
        private double weight;

        Group(String name, double price) {
            this.name = name;
            this.price = price;
        }

        double getValue() {
            return weight * price;
        }
    }

    static Report build(List<JsonObject> sales, String supplier, String item, String date) {
        List<JsonObject> lines = sales.stream().filter(sale -> supplier.isEmpty() || Json.code(sale, "supplier_code").equals(supplier))
            .filter(sale -> item.isEmpty() || Json.code(sale, "item_code").equals(item)).collect(Collectors.toList());
        if (lines.isEmpty()) {
            return null;
        }
        Report report = new Report("Price Summary " + date, Texts.tr("විකුණුම් මිල එකතුවක් ලෙස"));
        report.addNote(Texts.tr("දිනය") + " : " + date + "     " + Texts.tr("දු.අ") + " : " + Shop.BILL_PHONES.replace(",", ", "));
        report.addNote((supplier.isEmpty() ? "" : Texts.tr("සැපයුම්කරු") + ": " + supplier + "   ") + (item.isEmpty() ? "" : Texts.tr("භාණ්ඩය") + ": " + item));
        report.startTable(Texts.tr("නම"), Texts.tr("මලු"), Texts.tr("බැගින්"), Texts.tr("කිලෝ"), Texts.tr("අගය"));
        int packs = 0;
        double weight = 0;
        double value = 0;
        for (Group group : group(lines)) {
            report.addLine(group.name, group.packs, group.price, group.weight, group.getValue());
            packs += group.packs;
            weight += group.weight;
            value += group.getValue();
        }
        if (!supplier.isEmpty() || !item.isEmpty()) {
            report.addTotal("", packs, "", weight, value);
            addCommission(report, lines, value, !supplier.isEmpty());
        }
        return report;
    }

    /** By name, then by price. */
    private static List<Group> group(List<JsonObject> lines) {
        Map<String, Group> groups = new TreeMap<>();
        for (JsonObject line : lines) {
            double price = Json.number(line, "price_per_kg");
            String code = Json.code(line, "item_code");
            String name = Json.textOrEmpty(line, "item_name");
            Group group = groups.computeIfAbsent(code + "|" + price, key -> new Group(name.isEmpty() ? code : name, price));
            group.packs += Json.integer(line, "packs");
            group.weight += Json.number(line, "weight");
        }
        return groups.values().stream().sorted(Comparator.comparing((Group group) -> group.name).thenComparingDouble(group -> group.price))
            .collect(Collectors.toList());
    }

    private static void addCommission(Report report, List<JsonObject> lines, double value, boolean showsPercent) {
        double commission = lines.stream().mapToDouble(SupplierBill::commissionOf).sum();
        double gross = lines.stream().mapToDouble(SupplierBill::grossOf).sum();
        String percent = showsPercent && gross > 0 ? "  " + Ui.shortNumber(commission / gross * 100) + "%" : "";
        report.addHeading("");
        report.startTable(Texts.tr("එකතුව :"), Ui.money(value));
        report.addLine(Texts.tr("කොමිස් මුදල :") + percent, commission);
        report.addTotal(Texts.tr("අවසන් එකතුව :"), value - commission);
    }
}
