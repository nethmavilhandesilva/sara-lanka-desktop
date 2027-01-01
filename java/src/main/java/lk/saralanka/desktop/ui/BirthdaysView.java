package lk.saralanka.desktop.ui;

import javafx.geometry.Pos;
import javafx.scene.control.DatePicker;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

/** The birthdays of the suppliers. */
class BirthdaysView extends VBox implements Screen {

    private static final String ADDRESS = "/suppliers-report";

    private final Session session;
    private final DatePicker from = Ui.datePicker(null);
    private final DatePicker to = Ui.datePicker(null);
    private final RecordTable table = new RecordTable();

    BirthdaysView(Session session) {
        this.session = session;
        table.setScrolling();
        table.addColumn(Texts.tr("සංකේතය (Code)"), 200, "code");
        table.addColumn(Texts.tr("නම (Name)"), 400, "name");
        table.addColumn(Texts.tr("උපන් දිනය (DOB)"), 200, "dob");
        VBox.setVgrow(table, Priority.ALWAYS);
        HBox filter = new HBox(10, Ui.label(Texts.tr("සිට (From)")), from, Ui.label(Texts.tr("දක්වා (To)")), to,
            Ui.button(Texts.tr("සොයන්න"), this::showBetween, "primary-button"),
            Ui.button(Texts.tr("🎈 අද උපන් දින").replace("🎈 ", ""), () -> show("?today_birthday=true")), Ui.button(Texts.tr("සියල්ල"), () -> show("")));
        filter.setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("master-page");
        getChildren().addAll(Ui.label(Texts.tr("උපන් දින වාර්තාව (Birthday Report)"), "master-title"), filter, table);
    }

    @Override
    public void start() {
        show("");
    }

    private void showBetween() {
        String first = Ui.dateOf(from);
        String last = Ui.dateOf(to);
        if (first.isEmpty() || last.isEmpty()) {
            Ui.message(getScene().getWindow(), Texts.tr("කරුණාකර දිනයන් තෝරන්න."));
        } else {
            show("?start_date=" + first + "&end_date=" + last);
        }
    }

    private void show(String query) {
        session.run(() -> Json.objects(session.request("GET", ADDRESS + query, null).getArray()), table::show,
            problem -> Ui.message(getScene().getWindow(), problem.getMessage()));
    }
}
