package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.DatePicker;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.time.LocalDate;
import java.util.List;

/** Weight, packs and value of every item. */
class WeightReport extends ReportScreen {

    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);

    WeightReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("⚖️ බර අනුව වාර්තාව").replace("⚖️ ", ""));
        addDates(from, to);
        addButton(Texts.tr("වාර්තාව ලබාගන්න"), this::start);
    }

    /** Without dates: today. */
    @Override
    public void start() {
        String first = Ui.dateOf(from);
        String last = Ui.dateOf(to);
        JsonObject filter = Json.object("grn_code", "", "start_date", first, "end_date", last);
        load(() -> build(Json.objects(getSession().request("POST", "/report/weight", filter).getObject(), "sales"), period(first, last)));
    }

    static Report build(List<JsonObject> items, String period) {
        if (items.isEmpty()) {
            return null;
        }
        Report report = new Report("Weight Report " + LocalDate.now(), Texts.tr("📦 බර අනුව වාර්තාව (Weight Based Report)").replace("📦 ", ""));
        report.addNote(period.isEmpty() ? LocalDate.now().toString() : period);
        report.startTable(Texts.tr("අයිතම"), Texts.tr("බර (Weight)"), Texts.tr("මලු (Packs)"), Texts.tr("එකතුව (Net)"));
        double weight = 0;
        int packs = 0;
        double total = 0;
        for (JsonObject item : items) {
            report.addLine(Json.textOrEmpty(item, "item_name"), Json.number(item, "weight"), Json.integer(item, "packs"), Json.number(item, "total"));
            weight += Json.number(item, "weight");
            packs += Json.integer(item, "packs");
            total += Json.number(item, "total");
        }
        report.addTotal(Texts.tr("මුළු එකතුව (Total)"), weight, packs, total);
        return report;
    }
}
