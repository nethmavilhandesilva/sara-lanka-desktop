package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.TextField;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;

/** Everything received and paid today, and the cash that should be in hand. */
class FinancialReport extends ReportScreen {

    private static final String OPENING_CASH = "financialOpeningCash";

    private final Settings settings;
    private final TextField openingCash = Ui.numeric(Ui.field("0", 160, "number-field"));

    FinancialReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("ආදායම් / වියදම්"));
        this.settings = settings;
        openingCash.setText(settings.get(OPENING_CASH, "0"));
        openingCash.setOnAction(event -> applyOpeningCash());
        addFilter(Texts.tr("දවස ආරම්භයේ ලාච්චුවේ තිබූ මුදල"), openingCash);
        addButton("OK", this::applyOpeningCash);
    }

    private void applyOpeningCash() {
        settings.set(OPENING_CASH, openingCash.getText());
        start();
    }

    @Override
    public void start() {
        double opening = Json.number(openingCash.getText());
        load(() -> build(Json.child(getSession().request("GET", "/financial-report", null).getObject(), "data"), businessDate(), opening));
    }

    static Report build(JsonObject data, String date, double opening) {
        double sales = Json.number(data, "salesTotal");
        double suppliers = Json.number(data, "supplierTotalCost");
        Report report = new Report("Financial Report " + date, Texts.tr("📄 විකුණුම් වාර්තාව").replace("📄 ", ""));
        report.addNote(date);
        report.startTable(Texts.tr("විස්තරය"), Texts.tr("ලැබීම"), Texts.tr("ගෙවීම"));
        report.addLine(Texts.tr("මුළු වෙළදාමේ එකතුව"), sales, "");
        report.addLine(Texts.tr("කොමිස් අඩු කර ගොවියන්ට ගෙවූ මුදල"), "", suppliers);
        report.addLine(Texts.tr("දවස ආරම්භයේ ලාච්චුවේ තිබූ මුදල"), opening, "");
        double received = 0;
        double paid = 0;
        List<JsonObject> loans = Json.objects(data, "loanRows");
        for (JsonObject loan : loans) {
            double in = Math.abs(Json.number(loan, "received"));
            double out = Math.abs(Json.number(loan, "paid"));
            report.addLine(Json.textOrEmpty(loan, "description"), in == 0 ? "" : (Object) in, out == 0 ? "" : (Object) out);
            received += in;
            paid += out;
        }
        addSummary(report, data, opening, sales - opening + received - suppliers - paid);
        return report;
    }

    private static void addSummary(Report report, JsonObject data, double opening, double cashInHand) {
        double sales = Json.number(data, "salesTotal");
        report.addHeading(Texts.tr("මුළු එකතුව"));
        report.startTable(Texts.tr("විස්තරය"), Texts.tr("මුදල"));
        report.addLine(Texts.tr("වෙළදාමේ එකතුව - ලාච්චුවේ තිබූ මුදල :"), sales - opening);
        report.addTotal(Texts.tr("ඇතැති මුදල"), cashInHand);
        report.addLine(Texts.tr("මුළු කොමිස් ආදායම"), Json.number(data, "commissionProfit"));
        report.addLine(Texts.tr("මුළු හානිය"), Json.number(data, "totalDamages"));
        report.addLine(Texts.tr("අද දින පරණ නය"), Json.number(data, "totalOldLoans"));
        report.addLine(Texts.tr("අද දින නය ගැනීම"), Math.abs(Json.number(data, "totaltodayLoans")));
        report.addLine(Texts.tr("මුළු විකිණුම් ප්‍රමාණය"), Json.number(data, "totalQtySold"));
        report.addLine(Texts.tr("මුළු මුද්‍රිත බිල්පත්"), Json.integer(data, "totalBillsPrinted"));
        report.addLine(Texts.tr("පළමු බිල් මුද්‍රණ කාලය"), bill(data, "firstBillTime", "firstBillNo"));
        report.addLine(Texts.tr("අවසන් බිල් මුද්‍රණ කාලය"), bill(data, "lastBillTime", "lastBillNo"));
    }

    private static String bill(JsonObject data, String time, String number) {
        String first = Json.textOrEmpty(data, time);
        return first.isEmpty() ? "N/A" : first + "  (" + Texts.tr("බිල් අංකය:") + " " + Json.textOrEmpty(data, number) + ")";
    }
}
