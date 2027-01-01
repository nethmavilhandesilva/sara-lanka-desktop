package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.stream.Collectors;

/** A page with one of the master lists: search, add, change and delete. */
abstract class MasterList extends VBox implements Screen {

    private static final double SEARCH_WIDTH = 420;

    private final String address;
    private final TextField search;
    private final Label note = Ui.label("");
    private final RecordTable table = new RecordTable();
    private final Session session;
    private List<JsonObject> records = List.of();

    /** @param address the list in the API, for example "/items" */
    MasterList(Session session, String address, String title, String addText, String searchText) {
        this.session = session;
        this.address = address;
        search = Ui.upperCase(Ui.field(searchText, SEARCH_WIDTH));
        search.textProperty().addListener((property, before, text) -> showMatching());
        HBox tools = new HBox(12, Ui.button(addText, () -> openForm(null), "primary-button"), search, note);
        tools.setAlignment(Pos.CENTER_LEFT);
        table.setScrolling();
        VBox.setVgrow(table, Priority.ALWAYS);
        Label heading = Ui.label(title, "master-title");
        heading.setMaxWidth(Double.MAX_VALUE);
        getStyleClass().add("master-list");
        getChildren().addAll(heading, tools, table);
    }

    /** True when the record is found with this text. The text is in upper case and not empty. */
    abstract boolean isMatch(JsonObject record, String text);

    /** Opens the window to change the record, or to add one when it is null. */
    abstract void openForm(JsonObject record);

    /** The records in the order of the screen. */
    List<JsonObject> sort(List<JsonObject> unsorted) {
        return unsorted;
    }

    Session getSession() {
        return session;
    }

    RecordTable getTable() {
        return table;
    }

    List<JsonObject> getRecords() {
        return records;
    }

    /** Adds the last column with the buttons. */
    final void addActions(String changeText, String deleteQuestion) {
        table.addControls(Texts.tr("මෙහෙයුම්"), 206, record -> {
            Node change = Ui.button(changeText, () -> openForm(record), "edit-button");
            HBox buttons = new HBox(6, change, Ui.button(Texts.tr("මකන්න"), () -> delete(record, deleteQuestion), "delete-button"));
            buttons.setAlignment(Pos.CENTER);
            return buttons;
        });
    }

    @Override
    public void start() {
        read();
        search.requestFocus();
    }

    private void read() {
        session.run(() -> sort(Json.objects(session.request("GET", address, null).getArray())), list -> {
            records = list;
            showMatching();
        }, problem -> showNote(problem.getMessage(), false));
    }

    private void showMatching() {
        String text = search.getText().trim();
        table.show(text.isEmpty() ? records : records.stream().filter(record -> isMatch(record, text)).collect(Collectors.toList()));
    }

    private void showNote(String text, boolean isGood) {
        note.setText(text);
        note.getStyleClass().setAll("label", isGood ? "master-note" : "master-error");
    }

    /** Called by the form after the record was saved. */
    final void saved() {
        showNote(Texts.tr("සාර්ථකව සුරැකිණි!"), true);
        read();
    }

    private void delete(JsonObject record, String question) {
        if (!Ui.confirm(Ui.windowOf(this), question)) {
            return;
        }
        session.save(() -> session.request("DELETE", address + "/" + Json.id(record), null), answer -> {
            showNote("✓ " + Texts.tr("මකා දැමුවා."), true);
            read();
        }, problem -> showNote(problem.getMessage(), false));
    }
}
