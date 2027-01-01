package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.DatePicker;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.ArrayList;
import java.util.List;

/** Lines that were changed or deleted after they were saved. */
class AdjustmentReport extends ReportScreen {

    private static final String TITLE = "📦 වෙනස්කිරීම් වාර්තාව";

    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);

    AdjustmentReport(Session session, Settings settings) {
        super(session, settings, Texts.tr(TITLE).replace("📦 ", ""));
        addFilter(Texts.tr("පස්වර්ඩ් ඇතුල් කරන්න"), new ManagerPassword(from, to));
        addDates(from, to);
        addButton(Texts.tr("වාර්තාව ලබාගන්න"), this::start);
    }

    /** Without dates: the working day. */
    @Override
    public void start() {
        String first = Ui.dateOf(from);
        String last = Ui.dateOf(to);
        JsonObject filter = new JsonObject();
        if (!first.isEmpty()) {
            filter.addProperty("start_date", first);
        }
        if (!last.isEmpty()) {
            filter.addProperty("end_date", last);
        }
        load(() -> build(readAll(filter), businessDate(), period(first, last)));
    }

    /** The server sends the entries in pages of 20. */
    private List<JsonObject> readAll(JsonObject filter) {
        List<JsonObject> entries = new ArrayList<>();
        int page = 1;
        int lastPage;
        do {
            JsonObject answer = Json.child(getSession().request("POST", "/reports/salesadjustment/filter?page=" + page, filter).getObject(), "entries");
            entries.addAll(Json.objects(answer, "data"));
            lastPage = Json.integer(answer, "last_page");
            page++;
        } while (page <= lastPage);
        return entries;
    }

    static Report build(List<JsonObject> entries, String date, String period) {
        if (entries.isEmpty()) {
            return null;
        }
        Report report = new Report("Sales Adjustment Report " + date, Texts.tr(TITLE).replace("📦 ", ""));
        report.addNote(period.isEmpty() ? date : period);
        report.startTable(Texts.tr("විකුණුම්කරු"), Texts.tr("වර්ගය"), Texts.tr("බර"), Texts.tr("මිල"), Texts.tr("මලු"), Texts.tr("මුළු මුදල"),
            Texts.tr("බිල්පත් අංකය"), Texts.tr("පාරිභෝගික කේතය"), Texts.tr("වර්ගය (type)"), Texts.tr("දිනය සහ වේලාව"));
        for (JsonObject entry : entries) {
            String type = Json.textOrEmpty(entry, "type");
            String time = Ui.localTime(Json.textOrEmpty(entry, "original".equals(type) ? "original_created_at" : "created_at"));
            report.addColoredLine(colorOf(type), Json.textOrEmpty(entry, "code"), Json.textOrEmpty(entry, "item_name"), Json.number(entry, "weight"),
                Json.number(entry, "price_per_kg"), Json.integer(entry, "packs"), Json.number(entry, "total"), Json.textOrEmpty(entry, "bill_no"),
                Json.code(entry, "customer_code"), type, time);
        }
        return report;
    }

    private static String colorOf(String type) {
        switch (type) {
            case "original":
                return "#d1e7dd";
            case "updated":
                return "#fff3cd";
            case "deleted":
                return "#f8d7da";
            default:
                return null;
        }
    }
}
