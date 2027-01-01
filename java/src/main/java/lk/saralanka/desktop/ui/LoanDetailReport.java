package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Every loan taken and paid back, by customer, with the balance after each line. Shows the working day first. */
class LoanDetailReport extends ReportScreen {

    private static final String ALL_LOANS = "/customers-loans/data?start_date=2000-01-01&end_date=2100-12-31";

    private final ComboBox<Choice> customer = choices(Texts.tr("-- සියලුම ණය කරුවන් --"));
    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);
    private List<JsonObject> loans = List.of();
    private LocalDate today = LocalDate.now();

    LoanDetailReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("ණය වාර්තාව"));
        addFilter(Texts.tr("ණය කරු"), customer);
        addDates(from, to);
        addButton(Texts.tr("අද"), () -> showDays(today));
        addButton(Texts.tr("සියලුම දින"), () -> showDays(null));
        customer.setOnAction(event -> showLoans());
        from.valueProperty().addListener((property, before, date) -> showLoans());
        to.valueProperty().addListener((property, before, date) -> showLoans());
    }

    @Override
    public void start() {
        getSession().run(() -> getSession().request("GET", ALL_LOANS, null).getObject(), data -> {
            loans = Json.objects(data, "loans").stream().filter(loan -> isTaken(loan) || "old".equals(Json.text(loan, "loan_type"))).collect(Collectors.toList());
            loans.stream().map(LoanDetailReport::codeOf).distinct().sorted().forEach(code -> customer.getItems().add(new Choice(code, code)));
            String day = Json.textOrEmpty(data, "settingDate");
            today = day.length() < 10 ? LocalDate.now() : LocalDate.parse(day.substring(0, 10));
            showDays(today);
        }, this::failed);
    }

    private void showDays(LocalDate day) {
        from.setValue(day);
        to.setValue(day);
        showLoans();
    }

    private void showLoans() {
        show(build(loans, codeOf(customer), Ui.dateOf(from), Ui.dateOf(to)));
    }

    private static boolean isTaken(JsonObject loan) {
        return "today".equals(Json.text(loan, "loan_type"));
    }

    private static String codeOf(JsonObject loan) {
        String code = Json.code(loan, "customer_short_name");
        return code.isEmpty() ? "-" : code;
    }

    private static String dayOf(JsonObject loan) {
        String date = Json.textOrEmpty(loan, "date");
        return date.length() > 10 ? date.substring(0, 10) : date;
    }

    static Report build(List<JsonObject> loans, String customer, String from, String to) {
        Report report = new Report("Loan Report " + LocalDate.now(), Texts.tr("ණයට ගත් අයගේ විස්තර සටහන"));
        report.addNote(period(from, to));
        report.startTable(Texts.tr("ණය කරු"), Texts.tr("බිල් අංකය"), Texts.tr("විස්තරය"), Texts.tr("ලද ණය"), Texts.tr("අලුත් ණය"), Texts.tr("දිනය"), Texts.tr("ශේෂය"));
        Map<String, List<JsonObject>> byCustomer = new TreeMap<>();
        loans.stream().filter(loan -> customer.isEmpty() || codeOf(loan).equals(customer))
            .forEach(loan -> byCustomer.computeIfAbsent(codeOf(loan), code -> new ArrayList<>()).add(loan));
        double[] totals = new double[2];
        byCustomer.forEach((code, lines) -> addCustomer(report, code, lines, from, to, totals));
        report.addTotal(Texts.tr("මුළු එකතුව"), "", "", 0 - totals[0], totals[1], "", totals[1] - totals[0]);
        return report;
    }

    /** The balance counts all lines of the customer; the dates only choose which are shown. */
    private static void addCustomer(Report report, String code, List<JsonObject> loans, String from, String to, double[] totals) {
        loans.sort(Comparator.comparing(LoanDetailReport::dayOf).thenComparing(loan -> Json.textOrEmpty(loan, "created_at")).thenComparingLong(Json::id));
        double balance = 0;
        double paid = 0;
        double taken = 0;
        boolean isShown = false;
        for (JsonObject loan : loans) {
            double amount = Math.abs(Json.number(loan, "amount"));
            balance += isTaken(loan) ? amount : -amount;
            String day = dayOf(loan);
            if (!from.isEmpty() && day.compareTo(from) < 0 || !to.isEmpty() && day.compareTo(to) > 0) {
                continue;
            }
            isShown = true;
            paid += isTaken(loan) ? 0 : amount;
            taken += isTaken(loan) ? amount : 0;
            report.addLine(code, Json.textOrEmpty(loan, "bill_no"), Json.textOrEmpty(loan, "description"), isTaken(loan) ? "" : (Object) (-amount),
                isTaken(loan) ? (Object) amount : "", day, balance);
        }
        if (isShown) {
            report.addTotal(code + " " + Texts.tr("එකතුව"), "", "", 0 - paid, taken, "", taken - paid);
            totals[0] += paid;
            totals[1] += taken;
        }
    }
}
