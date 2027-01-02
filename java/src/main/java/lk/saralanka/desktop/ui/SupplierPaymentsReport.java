package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;

/** What was paid to the suppliers for their bills, in cash and by cheque, and what is left. */
class SupplierPaymentsReport extends ReportScreen {

    private static final String CHEQUE = "Cheque";

    private final ChoiceField type = new ChoiceField(Texts.tr("සියල්ල (All Types)"));
    private final ChoiceField status = new ChoiceField(Texts.tr("සියල්ල (All Status)"));

    SupplierPaymentsReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("ණය සහ ගෙවීම් වාර්තාව (Loan Report)"));
        type.getItems().addAll(new ChoiceField.Choice("Cash", Texts.tr("මුදල් (Cash)")), new ChoiceField.Choice(CHEQUE, Texts.tr("චෙක්පත් (Cheque)")));
        status.getItems().addAll(new ChoiceField.Choice("loan", Texts.tr("ණය සහිත (Loan Payments)")), new ChoiceField.Choice("not_loan", Texts.tr("ණය රහිත (Fully Paid)")));
        addFilter(Texts.tr("ගෙවීම් ක්‍රමය (Type)"), type);
        addFilter(Texts.tr("ණය තත්ත්වය (Status)"), status);
        type.setWhenChosen(() -> start());
        status.setWhenChosen(() -> start());
    }

    @Override
    public void start() {
        String address = "/supplier-loans/report?type=" + type.getCode() + "&status=" + status.getCode();
        load(() -> build(getSession().request("GET", address, null).getObject()));
    }

    static Report build(JsonObject data) {
        List<JsonObject> loans = Json.objects(data, "data");
        if (loans.isEmpty()) {
            return null;
        }
        Report report = new Report("Supplier Payments", Texts.tr("ණය සහ ගෙවීම් වාර්තාව (Loan Report)"));
        report.startTable(Texts.tr("දිනය"), Texts.tr("කේතය"), Texts.tr("බිල් අංකය"), Texts.tr("ක්‍රමය"), Texts.tr("ගෙවූ මුදල"), Texts.tr("ඉතිරි ණය"),
            Texts.tr("බැංකුව / විස්තර"));
        for (JsonObject loan : loans) {
            String time = Ui.localTime(Json.textOrEmpty(loan, "created_at"));
            String billNo = Json.textOrEmpty(loan, "bill_no");
            report.addLine(time.length() > 10 ? time.substring(0, 10) : time, Json.textOrEmpty(loan, "code"), billNo.isEmpty() ? "N/A" : billNo,
                Json.textOrEmpty(loan, "type"), Json.number(loan, "loan_amount"), Json.number(loan, "total_amount"), detailsOf(loan));
        }
        JsonObject summary = Json.child(data, "summary");
        report.addTotal(Texts.tr("වාර්තා ගණන (Total Records)") + " " + Json.integer(summary, "count"), "", "", "", Json.number(summary, "total_paid"),
            Json.number(summary, "total_loan_balance"));
        return report;
    }

    /** The cheque, or the notes of a cash payment. */
    static String detailsOf(JsonObject loan) {
        return CHEQUE.equals(Json.text(loan, "type"))
            ? Json.textOrEmpty(loan, "bank_name") + " | " + Json.textOrEmpty(loan, "cheque_no") + " | " + Json.textOrEmpty(loan, "realized_date")
            : Json.textOrEmpty(loan, "notes");
    }
}
