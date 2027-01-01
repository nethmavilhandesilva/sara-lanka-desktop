package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;

/** What every customer owes. */
class LoanListReport extends ReportScreen {

    LoanListReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("ණය වාර්තාව"));
    }

    @Override
    public void start() {
        load(() -> build(getSession().request("GET", "/customers-loans/report", null).getObject()));
    }

    static Report build(JsonObject data) {
        List<JsonObject> loans = Json.objects(data, "loans");
        if (loans.isEmpty()) {
            return null;
        }
        String date = Json.textOrEmpty(data, "settingDate");
        Report report = new Report("Loan Report " + date, Texts.tr("ණය වාර්තාව (Loan Report)"));
        report.addNote(date);
        report.startTable(Texts.tr("පාරිභෝගික නම (Customer Name)"), Texts.tr("මුදල (Amount Rs.)"), "");
        double total = 0;
        for (JsonObject loan : loans) {
            double amount = Json.number(loan, "total_amount");
            String highlight = Json.textOrEmpty(loan, "highlight_color");
            report.addColoredLine(colorOf(highlight), Json.textOrEmpty(loan, "customer_short_name"), Math.abs(amount), statusOf(highlight));
            total += amount;
        }
        report.addTotal("Grand Total:", Math.abs(total));
        return report;
    }

    private static String colorOf(String highlight) {
        switch (highlight) {
            case "orange-highlight":
                return "#fff3e0";
            case "blue-highlight":
                return "#e3f2fd";
            case "red-highlight":
                return "#ffebee";
            default:
                return null;
        }
    }

    private static String statusOf(String highlight) {
        switch (highlight) {
            case "orange-highlight":
                return "Non realized cheques";
            case "blue-highlight":
                return "Realized cheques";
            case "red-highlight":
                return "Returned cheques";
            default:
                return "";
        }
    }
}
