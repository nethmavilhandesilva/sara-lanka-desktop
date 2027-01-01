package lk.saralanka.desktop.ui;

import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.ApiResponse;
import lk.saralanka.desktop.data.Json;
import lk.saralanka.desktop.data.XlsxFile;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/** A page with a report: what to show is chosen above, the report is below. It can be printed and saved for Excel. */
abstract class ReportScreen extends VBox implements Screen {

    private static final Logger LOG = Logger.getLogger(ReportScreen.class.getName());
    private static final double FONT_SIZE = 14;
    private static final double WIDEST = 1100;
    /** Space for the scroll bar and the margins beside the rows. */
    private static final double SIDES = 50;

    private final Session session;
    private final BillPrinter printer;
    private final FlowPane filters = new FlowPane(12, 8);
    private final Label reportTitle = Ui.label("", "report-title");
    private final Label note = Ui.label("", "master-error");
    private final Label hint = new Label(Texts.tr("ඉහළින් තෝරා බොත්තම ඔබන්න. වාර්තාව මෙහි පෙන්වයි."));
    private final ListView<Report.Row> rows = new ListView<>();
    private final Button print = Ui.button(Texts.tr("මුද්‍රණය"), this::print, "amber-button");
    private final Button excel = Ui.button("Excel", this::saveExcel, "primary-button");
    private final String title;
    private Report report;
    /** Grows with every request; an answer to an earlier one is ignored. */
    private int asked;

    ReportScreen(Session session, Settings settings, String title) {
        this.session = session;
        this.title = title;
        printer = new BillPrinter(settings);
        filters.setAlignment(Pos.BOTTOM_LEFT);
        filters.setRowValignment(VPos.BOTTOM);
        rows.getStyleClass().add("report-paper");
        rows.setFocusTraversable(false);
        rows.setCellFactory(view -> new RowCell());
        rows.widthProperty().addListener((property, before, width) -> rows.refresh());
        hint.getStyleClass().add("report-hint");
        rows.setPlaceholder(hint);
        VBox.setVgrow(rows, Priority.ALWAYS);
        HBox tools = new HBox(10, reportTitle, Ui.spacer(), note, excel, print);
        tools.setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("master-page");
        filters.getStyleClass().add("filters");
        // Some reports ask for nothing
        filters.visibleProperty().bind(Bindings.isNotEmpty(filters.getChildren()));
        filters.managedProperty().bind(filters.visibleProperty());
        getChildren().add(Ui.panel(title, filters, tools, rows));
        show(null);
    }

    private class RowCell extends ListCell<Report.Row> {
        @Override
        protected void updateItem(Report.Row row, boolean empty) {
            super.updateItem(row, empty);
            double width = Math.min(WIDEST, rows.getWidth() - SIDES);
            setGraphic(empty || row == null || width <= 0 ? null : new ReportRows(width, FONT_SIZE, Ui.screenFont()).draw(row));
        }
    }

    Session getSession() {
        return session;
    }

    // ------------------------------------------------------------------ filters

    /** Adds a control with its label above it. */
    final void addFilter(String label, Node control) {
        filters.getChildren().add(new VBox(3, Ui.label(label, "form-label"), control));
    }

    /** Adds the field for the manager's password that opens the dates, and says so. */
    final void addPassword(DatePicker from, DatePicker to) {
        addFilter(Texts.tr("පස්වර්ඩ් (දිනයන් විවෘත කිරීමට)"), new ManagerPassword(from, to));
    }

    final void addButton(String text, Runnable action) {
        filters.getChildren().add(Ui.button(text, action, "report-button"));
    }

    /** Adds "from" and "to". */
    final void addDates(DatePicker from, DatePicker to) {
        addFilter(Texts.tr("ආරම්භ දිනය"), from);
        addFilter(Texts.tr("අවසන් දිනය"), to);
    }

    /** A list to choose a code from; its first entry stands for no choice. */
    static ComboBox<Choice> choices(String noChoice) {
        ComboBox<Choice> box = new ComboBox<>();
        box.setPrefWidth(230);
        box.getItems().add(new Choice("", noChoice));
        box.getSelectionModel().select(0);
        return box;
    }

    /** One entry of a choice list. */
    static final class Choice {
        private final String code;
        private final String text;

        Choice(String code, String text) {
            this.code = code;
            this.text = text;
        }

        @Override
        public String toString() {
            return text;
        }
    }

    static String codeOf(ComboBox<Choice> box) {
        return box.getValue() == null ? "" : box.getValue().code;
    }

    /** Reads a list from the server and adds "code - name" for each record. */
    final void fill(ComboBox<Choice> box, String address, String listField, String codeField, String nameField) {
        session.run(() -> {
            ApiResponse answer = session.request("GET", address, null);
            return listField == null ? Json.objects(answer.getArray()) : Json.objects(answer.getObject(), listField);
        }, list -> list.forEach(record -> {
            String code = Json.textOrEmpty(record, codeField);
            String name = nameField == null ? "" : Json.textOrEmpty(record, nameField);
            box.getItems().add(new Choice(code, name.isEmpty() ? code : code + " - " + name));
        }), this::failed);
    }

    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ report

    /** Reads the report in the background and shows it. Null means that there are no records. */
    final void load(Supplier<Report> work) {
        load(work, loaded -> { });
    }

    /** The working day of the shop. Waits for the server; not for the JavaFX thread. */
    final String businessDate() {
        return Json.textOrEmpty(session.request("GET", "/settings", null).getObject(), "value");
    }

    /** "from - to" for the report's head, or an empty text. */
    static String period(String from, String to) {
        return from.isEmpty() && to.isEmpty() ? "" : from + " - " + to;
    }

    final void load(Supplier<Report> work, Consumer<Report> whenShown) {
        int number = ++asked;
        note.setText("");
        hint.setText(Texts.tr("පූරණය වෙමින්..."));
        session.run(work, loaded -> {
            if (number == asked) {
                show(loaded);
                note.setText("");
                hint.setText(Texts.tr("වාර්තා නොමැත."));
                whenShown.accept(loaded);
            }
        }, this::failed);
    }

    /** Shows why something could not be read. */
    final void failed(RuntimeException problem) {
        LOG.log(Level.WARNING, "Report not read", problem);
        note.setText(problem.getMessage());
    }

    final void show(Report next) {
        report = next;
        boolean isSameTitle = next == null || next.getTitle().equals(title);
        reportTitle.setText(isSameTitle ? "" : next.getTitle()); // the title of the page already says it
        rows.getItems().setAll(next == null ? List.of() : next.getRows());
        print.setDisable(next == null);
        excel.setDisable(next == null);
    }

    /** Reports are for A4 paper, so the print window is always shown to choose the printer. */
    private void print() {
        String problem = printer.printWithWindow(ReportRows.layOut(report), Ui.windowOf(this));
        if (problem != null) {
            Ui.message(Ui.windowOf(this), problem);
        }
    }

    private void saveExcel() {
        FileChooser chooser = new FileChooser();
        chooser.setInitialFileName(report.getName().replace(' ', '_') + ".xlsx");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Excel", "*.xlsx"));
        File file = chooser.showSaveDialog(Ui.windowOf(this));
        if (file != null) {
            saveExcel(file);
        }
    }

    final void saveExcel(File file) {
        try {
            XlsxFile.write(file.toPath(), report.toExcel());
            note.setText("✓ " + file.getName());
        } catch (IOException e) {
            Ui.message(Ui.windowOf(this), Texts.tr("ගොනුව සුරැකීමට නොහැකි විය. එය Excel හි විවෘතව තිබේද?") + "\n" + e.getMessage());
        }
    }
}
