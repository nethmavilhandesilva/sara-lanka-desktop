package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Saved sales by customer and bill. */
class SalesReport extends ReportScreen {

    private static final String TITLE = "සකස් කළ විකුණුම් සාරාංශය";

    private final ComboBox<Choice> supplier = choices(Texts.tr("-- සියලුම --"));
    private final ComboBox<Choice> item = choices(Texts.tr("-- සියලුම --"));
    private final ComboBox<Choice> customer = choices(Texts.tr("-- සියලුම පාරිභෝගිකයන් --"));
    private final ComboBox<Choice> billNo = choices(Texts.tr("-- සියලුම --"));
    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);
    private final TextField smallest = Ui.numeric(Ui.field("0.00", 110));
    private final TextField largest = Ui.numeric(Ui.field("", 110));

    SalesReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("විකුණුම් වාර්තාව"));
        addFilter(Texts.tr("සැපයුම්කරු"), supplier);
        addFilter(Texts.tr("භාණ්ඩය"), item);
        addFilter(Texts.tr("පාරිභෝගික කේතය"), customer);
        addFilter(Texts.tr("බිල් අංකය"), billNo);
        addDates(from, to);
        addFilter(Texts.tr("එකතුව") + " >=", smallest);
        addFilter(Texts.tr("එකතුව") + " <=", largest);
        addButton(Texts.tr("වාර්තාව ලබාගන්න"), this::read);
    }

    @Override
    public void start() {
        fill(supplier, "/suppliersall", "suppliers", "code", "name");
        fill(item, "/allitems", "items", "no", "type");
        fill(customer, "/customersall", "customers", "customer_code", null);
        fill(billNo, "/bill-numbers", "billNos", "bill_no", null);
    }

    private void read() {
        String first = Ui.dateOf(from);
        String last = Ui.dateOf(to);
        String address = "/sales-report?supplier_code=" + encode(codeOf(supplier)) + "&item_code=" + encode(codeOf(item)) + "&customer_code="
            + encode(codeOf(customer)) + "&bill_no=" + encode(codeOf(billNo)) + "&start_date=" + first + "&end_date=" + last;
        double least = Json.number(smallest.getText());
        double most = largest.getText().isEmpty() ? Double.MAX_VALUE : Json.number(largest.getText());
        load(() -> {
            List<JsonObject> sales = Json.objects(getSession().request("GET", address, null).getObject(), "salesData").stream()
                .filter(sale -> valueOf(sale) >= least && valueOf(sale) <= most).collect(Collectors.toList());
            return build(sales, businessDate(), period(first, last));
        });
    }

    private static double valueOf(JsonObject sale) {
        return Json.number(sale, "weight") * Json.number(sale, "price_per_kg");
    }

    private static String textOr(JsonObject sale, String field, String otherwise) {
        String text = Json.textOrEmpty(sale, field);
        return text.isEmpty() ? otherwise : text;
    }

    static Report build(List<JsonObject> sales, String date, String period) {
        if (sales.isEmpty()) {
            return null;
        }
        Report report = new Report("Sales Report " + date, Texts.tr(TITLE));
        report.addNote(period.isEmpty() ? date : period);
        Map<String, Map<String, List<JsonObject>>> customers = new LinkedHashMap<>();
        sales.forEach(sale -> customers.computeIfAbsent(textOr(sale, "customer_code", "-"), code -> new LinkedHashMap<>())
            .computeIfAbsent(textOr(sale, "bill_no", "-"), number -> new ArrayList<>()).add(sale));
        double total = 0;
        for (Map.Entry<String, Map<String, List<JsonObject>>> customer : customers.entrySet()) {
            double customerTotal = addBills(report, customer.getKey(), customer.getValue());
            report.addHeading(Texts.tr("පාරිභෝගික එකතුව:") + " " + customer.getKey() + "  Rs. " + Ui.money(customerTotal));
            total += customerTotal;
        }
        report.addHeading(Texts.tr("මුළු එකතුව (Grand Total):") + "  Rs. " + Ui.money(total));
        report.setExcel(buildExcel(sales, total));
        return report;
    }

    /** One table for each bill. Returns the total of the customer. */
    private static double addBills(Report report, String customer, Map<String, List<JsonObject>> bills) {
        double customerTotal = 0;
        for (Map.Entry<String, List<JsonObject>> bill : bills.entrySet()) {
            report.addHeading(customer + "  -  " + Texts.tr("🧾 බිල් අංකය:").replace("🧾 ", "") + " " + bill.getKey());
            report.startTable(Texts.tr("දිනය"), Texts.tr("භාණ්ඩ නාමය"), Texts.tr("බර (kg)"), Texts.tr("මිල/kg"), Texts.tr("එකතුව"));
            double billTotal = 0;
            for (JsonObject sale : bill.getValue()) {
                report.addLine(Json.textOrEmpty(sale, "Date"), Json.textOrEmpty(sale, "item_name"), Json.number(sale, "weight"),
                    Json.number(sale, "price_per_kg"), valueOf(sale));
                billTotal += valueOf(sale);
            }
            report.addTotal(Texts.tr("එකතුව"), "", "", "", billTotal);
            customerTotal += billTotal;
        }
        return customerTotal;
    }

    /** For Excel all lines are in one table. */
    private static Report buildExcel(List<JsonObject> sales, double total) {
        Report report = new Report("Sales Report", Texts.tr(TITLE));
        report.startTable("Date", "Customer", "Bill No", "Item", "Weight", "Price", "Total");
        sales.forEach(sale -> report.addLine(Json.textOrEmpty(sale, "Date"), Json.textOrEmpty(sale, "customer_code"), Json.textOrEmpty(sale, "bill_no"),
            Json.textOrEmpty(sale, "item_name"), Json.number(sale, "weight"), Json.number(sale, "price_per_kg"), valueOf(sale)));
        report.addTotal("GRAND TOTAL", "", "", "", "", "", total);
        return report;
    }
}
