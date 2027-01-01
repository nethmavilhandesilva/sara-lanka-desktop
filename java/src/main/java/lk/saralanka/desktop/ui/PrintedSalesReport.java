package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.stream.Collectors;

/** Printed bills of every customer: cash bills, or credit bills with what was paid and what is left. */
class PrintedSalesReport extends ReportScreen {

    private static final String CREDIT = "Y";

    private final ComboBox<Choice> kind = choices(Texts.tr("අත්පිට මුදල් (Cash)"));
    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);

    PrintedSalesReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("මුද්‍රිත විකුණුම් වාර්තාව"));
        kind.getItems().add(new Choice(CREDIT, Texts.tr("ණය (Credit)")));
        kind.setOnAction(event -> start());
        addFilter(Texts.tr("ගනුදෙනු වර්ගය"), kind);
        addDates(from, to);
        addButton(Texts.tr("සෙවීම (Search)"), this::start);
    }

    @Override
    public void start() {
        boolean isCredit = CREDIT.equals(codeOf(kind));
        String first = Ui.dateOf(from);
        String last = Ui.dateOf(to);
        load(() -> build(Json.child(getSession().request("GET", "/sales-report/printed?transaction_type=" + (isCredit ? "Y" : "N"), null).getObject(), "data"),
            isCredit, first, last));
    }

    private static boolean isBetween(String day, String first, String last) {
        return (first.isEmpty() || day.compareTo(first) >= 0) && (last.isEmpty() || day.compareTo(last) <= 0);
    }

    private static String dayOf(JsonObject sale) {
        String time = Ui.localTime(Json.textOrEmpty(sale, "created_at"));
        return time.length() > 10 ? time.substring(0, 10) : time;
    }

    /** @param data the sales of every customer, or null */
    static Report build(JsonObject data, boolean isCredit, String first, String last) {
        Report report = new Report("Printed Sales Report", Texts.tr("මුද්‍රිත විකුණුම් වාර්තාව") + " | " + Texts.tr(isCredit ? "ණය (Credit)" : "අත්පිට මුදල් (Cash)"));
        double total = 0;
        for (String customer : data == null ? List.<String>of() : List.copyOf(data.keySet())) {
            List<JsonObject> sales = Json.objects(data, customer).stream().filter(sale -> isBetween(dayOf(sale), first, last)).collect(Collectors.toList());
            if (!sales.isEmpty()) {
                total += addCustomer(report, customer, sales, isCredit);
            }
        }
        if (report.getRows().isEmpty()) {
            return null;
        }
        report.addHeading(Texts.tr("මුළු විකුණුම් එකතුව (Grand Total)") + "  Rs. " + Ui.money(total));
        return report;
    }

    private static double addCustomer(Report report, String customer, List<JsonObject> sales, boolean isCredit) {
        report.addHeading(Texts.tr("පාරිභෝගිකයා:") + " " + customer);
        if (isCredit) {
            report.startTable(Texts.tr("බිල් අංකය"), Texts.tr("දිනය"), Texts.tr("මුළු එකතුව (Rs.)"), Texts.tr("ගෙවූ මුදල"), Texts.tr("ශේෂය"));
        } else {
            report.startTable(Texts.tr("බිල් අංකය"), Texts.tr("දිනය"), Texts.tr("මුළු එකතුව (Rs.)"));
        }
        double total = 0;
        double given = 0;
        for (JsonObject sale : sales) {
            double amount = Json.number(sale, "total");
            double paid = Json.number(sale, "given_amount");
            addRow(report, isCredit, false, Json.textOrEmpty(sale, "bill_no"), dayOf(sale), amount, paid);
            total += amount;
            given += paid;
        }
        addRow(report, isCredit, true, Texts.tr("පාරිභෝගික එකතුව:"), "", total, given);
        return total;
    }

    private static void addRow(Report report, boolean isCredit, boolean isTotal, String first, String second, double amount, double paid) {
        Object[] cells = isCredit ? new Object[] {first, second, amount, paid, amount - paid} : new Object[] {first, second, amount};
        if (isTotal) {
            report.addTotal(cells);
        } else {
            report.addLine(cells);
        }
    }
}
