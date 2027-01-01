package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.ComboBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

/** Everything about one supplier: address, advance, sales and payments. */
class FarmerReport extends ReportScreen {

    private final ComboBox<Choice> supplier = choices(Texts.tr("ගොවි කේතය තෝරන්න..."));

    FarmerReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("සැපයුම්කරු වාර්තාව"));
        addFilter(Texts.tr("වාර්තාව බැලීම සඳහා සැපයුම්කරු තෝරන්න"), supplier);
        supplier.setOnAction(event -> read());
    }

    @Override
    public void start() {
        fill(supplier, "/suppliers/all-codes", null, "code", "name");
    }

    private void read() {
        String code = codeOf(supplier);
        if (code.isEmpty()) {
            show(null);
        } else {
            load(() -> build(getSession().request("GET", "/suppliers/full-report?code=" + encode(code), null).getObject()));
        }
    }

    static Report build(JsonObject data) {
        JsonObject profile = Json.child(data, "profile");
        String code = Json.textOrEmpty(profile, "code");
        Report report = new Report("Supplier " + code, Json.textOrEmpty(profile, "name") + " (" + code + ")");
        report.addNote(Texts.tr("ලිපිනය") + ": " + Json.textOrEmpty(profile, "address"));
        report.addNote(Texts.tr("දුරකථන අංකය") + ": " + Json.textOrEmpty(profile, "telephone_no"));
        report.addNote(Texts.tr("පවතින අත්තිකාරම්") + ": " + Texts.tr("රු.") + " " + Ui.money(Json.number(profile, "advance_amount")));
        report.addHeading(Texts.tr("විකුණුම් ඉතිහාසය (Sales)"));
        report.startTable(Texts.tr("දිනය"), Texts.tr("අයිතමය"), Texts.tr("බර (Kg)"), Texts.tr("මුළු අගය"));
        Json.objects(data, "sales").forEach(sale -> report.addLine(Json.textOrEmpty(sale, "Date"), Json.textOrEmpty(sale, "item_name"),
            Json.number(sale, "weight"), Json.number(sale, "SupplierTotal")));
        report.addHeading(Texts.tr("ණය සහ ගෙවීම් වාර්තා (Loans/Payments)"));
        report.startTable(Texts.tr("බිල් අං"), Texts.tr("ගෙවූ මුදල"), Texts.tr("ඉතිරි මුදල"), Texts.tr("ක්‍රමය"));
        Json.objects(data, "loans").forEach(loan -> report.addLine(Json.textOrEmpty(loan, "bill_no"), Json.number(loan, "loan_amount"),
            Json.number(loan, "total_amount"), Json.textOrEmpty(loan, "type")));
        return report;
    }
}
