package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;

/** All sales of one item: today's, or those of earlier days with the manager's password. */
class ItemReport extends ReportScreen {

    private final ComboBox<Choice> item = choices(Texts.tr("-- අයිතමයක් තෝරන්න --"));
    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);

    ItemReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("📦 අයිතමය අනුව වාර්තාව").replace("📦 ", ""));
        addFilter(Texts.tr("අයිතමය"), item);
        addFilter(Texts.tr("පස්වර්ඩ් ඇතුල් කරන්න"), new ManagerPassword(from, to));
        addDates(from, to);
        addButton(Texts.tr("වාර්තාව ලබාගන්න"), this::read);
    }

    @Override
    public void start() {
        fill(item, "/allitems", "items", "no", "type");
    }

    private void read() {
        String code = codeOf(item);
        if (code.isEmpty()) {
            Ui.message(getScene().getWindow(), "Please select an item");
            return;
        }
        String first = Ui.dateOf(from);
        String last = Ui.dateOf(to);
        String address = "/item-report?item_code=" + encode(code) + (first.isEmpty() || last.isEmpty() ? "" : "&start_date=" + first + "&end_date=" + last);
        load(() -> build(Json.objects(getSession().request("GET", address, null).getObject(), "sales"), businessDate(), period(first, last)));
    }

    static Report build(List<JsonObject> sales, String date, String period) {
        if (sales.isEmpty()) {
            return null;
        }
        Report report = new Report("Item Report " + date, Texts.tr("📦 අයිතමය අනුව වාර්තාව").replace("📦 ", ""));
        report.addNote(period.isEmpty() ? date : period);
        report.addNote(Texts.tr("අයිතමය:") + " " + Json.textOrEmpty(sales.get(0), "item_name") + " (" + Json.textOrEmpty(sales.get(0), "item_code") + ")");
        report.startTable(Texts.tr("බිල් අංකය"), Texts.tr("මලු"), Texts.tr("බර (kg)"), Texts.tr("මිල (Rs/kg)"), Texts.tr("එකතුව (Rs)"), Texts.tr("ගෙණුම්කරු"),
            Texts.tr("කේතය"));
        int packs = 0;
        double weight = 0;
        double total = 0;
        for (JsonObject sale : sales) {
            report.addLine(Json.textOrEmpty(sale, "bill_no"), Json.integer(sale, "packs"), Json.number(sale, "weight"), Json.number(sale, "price_per_kg"),
                Json.number(sale, "total"), Json.textOrEmpty(sale, "customer_code"), Json.textOrEmpty(sale, "item_code"));
            packs += Json.integer(sale, "packs");
            weight += Json.number(sale, "weight");
            total += Json.number(sale, "total");
        }
        report.addTotal(Texts.tr("මුළු එකතුව:"), packs, weight, "", total);
        return report;
    }
}
