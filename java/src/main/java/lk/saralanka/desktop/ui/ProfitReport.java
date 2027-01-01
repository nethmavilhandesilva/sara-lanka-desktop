package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.TextField;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;

/** The profit from every supplier. */
class ProfitReport extends ReportScreen {

    private final TextField search = Ui.upperCase(Ui.field("Supplier Code", 220));
    private List<JsonObject> profits = List.of();
    private String date = "";

    ProfitReport(Session session, Settings settings) {
        super(session, settings, Texts.tr("සැපයුම් ලාභ"));
        addFilter(Texts.tr("සොයන්න"), search);
        search.textProperty().addListener((property, before, text) -> show(build(profits, text.trim(), date)));
    }

    @Override
    public void start() {
        getSession().run(() -> Json.object("profits", getSession().request("GET", "/sales/profit-by-supplier", null).getArray(), "date", businessDate()), data -> {
            profits = Json.objects(data, "profits");
            date = Json.textOrEmpty(data, "date");
            show(build(profits, search.getText().trim(), date));
        }, this::failed);
    }

    static Report build(List<JsonObject> profits, String search, String date) {
        Report report = new Report("Supplier Profit Report " + date, "Supplier Profit Report");
        report.addNote(date);
        report.startTable("Supplier Code", "Total Profit (Rs.)");
        double total = 0;
        boolean isEmpty = true;
        for (JsonObject profit : profits) {
            String code = Json.textOrEmpty(profit, "supplier_code");
            if (code.toUpperCase().contains(search)) {
                report.addLine(code.isEmpty() ? "UNKNOWN" : code, Json.number(profit, "total_profit"));
                total += Json.number(profit, "total_profit");
                isEmpty = false;
            }
        }
        report.addTotal(Texts.tr("මුළු එකතුව (Total)"), total);
        return isEmpty ? null : report;
    }
}
