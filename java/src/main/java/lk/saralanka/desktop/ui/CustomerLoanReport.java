package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;

/** The loans of one customer with the balance after each line. */
class CustomerLoanReport extends ReportScreen {

    private final ComboBox<Choice> customer = choices(Texts.tr("-- තෝරන්න --"));
    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);

    CustomerLoanReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("📄 පාරිභෝගික ණය වාර්තාව").replace("📄 ", ""));
        addFilter(Texts.tr("ගැනුම්කරු තෝරන්න"), customer);
        addFilter(Texts.tr("මුරපදය (Password)"), new ManagerPassword(from, to));
        addDates(from, to);
        addButton(Texts.tr("වාර්තාව පෙන්වන්න"), this::read);
    }

    @Override
    public void start() {
        fill(customer, "/customers", null, "short_name", null);
    }

    private void read() {
        String code = codeOf(customer);
        if (code.isEmpty()) {
            Ui.message(getScene().getWindow(), Texts.tr("කරුණාකර ගැනුම්කරු තෝරන්න"));
            return;
        }
        JsonObject filter = Json.object("customer_short_name", code, "start_date", Ui.dateOf(from), "end_date", Ui.dateOf(to));
        load(() -> build(getSession().request("POST", "/loan-report-results", filter).getObject(), code));
    }

    static Report build(JsonObject data, String customer) {
        List<JsonObject> loans = Json.objects(data, "loans");
        if (loans.isEmpty()) {
            return null;
        }
        String date = Json.textOrEmpty(data, "reportDate");
        Report report = new Report("Loan Report " + customer + " " + date, "Loan Report - " + customer);
        report.addNote(date);
        report.startTable(Texts.tr("දිනය"), Texts.tr("විස්තරය"), Texts.tr("ලබීම්"), Texts.tr("ගැනීම"), Texts.tr("ශේෂය"));
        double received = 0;
        double paid = 0;
        for (JsonObject loan : loans) {
            double amount = Json.number(loan, "amount");
            boolean isReceived = "old".equals(Json.text(loan, "loan_type"));
            boolean isPaid = "today".equals(Json.text(loan, "loan_type"));
            received += isReceived ? amount : 0;
            paid += isPaid ? amount : 0;
            report.addLine(Json.textOrEmpty(loan, "Date"), Json.textOrEmpty(loan, "description"), isReceived ? (Object) amount : "", isPaid ? (Object) amount : "",
                Math.abs(paid - received));
        }
        report.addTotal(Texts.tr("එකතුව (Totals):"), "", received, paid, Math.abs(paid - received));
        return report;
    }
}
