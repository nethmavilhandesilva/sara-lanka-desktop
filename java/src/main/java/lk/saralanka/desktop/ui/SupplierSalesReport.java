package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.DatePicker;
import javafx.scene.control.TextField;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** What was sold for every supplier, separately for lines with and without a supplier bill. */
class SupplierSalesReport extends ReportScreen {

    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);
    private final TextField billNo = Ui.field(Texts.tr("සැපයුම්කරු බිල් අංකය ඇතුලත් කරන්න..."), 260);
    private JsonObject data = new JsonObject();

    SupplierSalesReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("සැපයුම්කරු අනුව වාර්තාව"));
        addDates(from, to);
        addButton(Texts.tr("සොයන්න"), this::start);
        addFilter(Texts.tr("සැපයුම්කරු බිල් අංකය අනුව සොයන්න"), billNo);
        billNo.textProperty().addListener((property, before, text) -> showMatching());
    }

    /** Without dates: today. */
    @Override
    public void start() {
        String first = Ui.dateOf(from);
        String last = Ui.dateOf(to);
        String dates = first.isEmpty() || last.isEmpty() ? "" : "?start_date=" + first + "&end_date=" + last;
        getSession().run(() -> getSession().request("GET", "/supplier-report" + dates, null).getObject(), answer -> {
            data = answer;
            showMatching();
        }, this::failed);
    }

    private void showMatching() {
        show(build(data, billNo.getText().trim(), period(Ui.dateOf(from), Ui.dateOf(to))));
    }

    static Report build(JsonObject data, String billNo, String period) {
        Report report = new Report("Supplier Report", Texts.tr("සැපයුම්කරු අනුව වාර්තාව"));
        if (!period.isEmpty()) {
            report.addNote(period);
        }
        double[] totals = new double[2];
        addGroups(report, Texts.tr("බිල් නොකළ වාර්තා"), Json.child(data, "nonBilled"), billNo, totals);
        addGroups(report, Texts.tr("බිල් කළ වාර්තා"), Json.child(data, "billed"), billNo, totals);
        if (report.getRows().stream().noneMatch(row -> row.getKind() == Report.Kind.TOTAL)) {
            return null;
        }
        report.addHeading(Texts.tr("සම්පූර්ණ එකතුව (Grand Total):") + "  " + Ui.money(totals[0]));
        report.addHeading(Texts.tr("සම්පූර්ණ ලාභය (Grand Profit):") + "  " + Ui.money(totals[1]));
        return report;
    }

    /** Adds one table for each supplier, and its value and profit to the totals. */
    private static void addGroups(Report report, String title, JsonObject groups, String billNo, double[] totals) {
        Set<String> names = groups == null ? Set.of() : groups.keySet();
        boolean hasTitle = false;
        for (String name : names) {
            List<JsonObject> sales = Json.objects(groups, name).stream()
                .filter(sale -> billNo.isEmpty() || Json.code(sale, "supplier_bill_no").contains(Json.code(billNo))).collect(Collectors.toList());
            if (sales.isEmpty()) {
                continue;
            }
            if (!hasTitle) {
                report.addHeading(title);
                hasTitle = true;
            }
            report.addHeading(Texts.tr("සැපයුම්කරු:") + " " + name + "   (" + Texts.tr("වාර්තා ගණන:") + " " + sales.size() + ")");
            report.startTable(Texts.tr("දිනය"), Texts.tr("අයිතම කේතය"), Texts.tr("අයිතමය"), Texts.tr("ගනුදෙනුකරු"), Texts.tr("බර"), Texts.tr("මිල"),
                Texts.tr("එකතුව"), Texts.tr("ලාභය"));
            double value = 0;
            double profit = 0;
            for (JsonObject sale : sales) {
                report.addLine(Json.textOrEmpty(sale, "Date"), Json.textOrEmpty(sale, "item_code"), Json.textOrEmpty(sale, "item_name"),
                    Json.textOrEmpty(sale, "customer_code"), Json.number(sale, "SupplierWeight"), Json.number(sale, "SupplierPricePerKg"),
                    Json.number(sale, "SupplierTotal"), Json.number(sale, "profit"));
                value += Json.number(sale, "SupplierTotal");
                profit += Json.number(sale, "profit");
            }
            report.addTotal(Texts.tr("මුළු එකතුව:"), "", "", "", "", "", value, profit);
            totals[0] += value;
            totals[1] += profit;
        }
    }
}
