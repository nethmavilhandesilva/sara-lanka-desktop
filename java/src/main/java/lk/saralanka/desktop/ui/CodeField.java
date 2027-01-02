package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Bounds;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Popup;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A field to choose a supplier or an item by typing its code. A table below the field shows what matches.
 * As soon as the typed letters are exactly one code, and no longer code starts with them, it is chosen without Enter;
 * this can be switched off.
 */
class CodeField extends TextField {

    private static final double TABLE_HEIGHT = 260;

    private final String codeColumn;
    private final Function<String, List<JsonObject>> search;
    private final Function<JsonObject, String> display;
    private final TableView<JsonObject> table = new TableView<>();
    private final Popup popup = new Popup();

    private boolean choosesAtOnce = true;
    private JsonObject chosen;
    private boolean typing;
    private boolean settingText;
    private Runnable whenDone = () -> { };
    private Runnable whenChosen = () -> { };

    /**
     * @param codeColumn  the field of the record that is typed
     * @param nameColumn  the field that is shown beside it
     * @param search      returns the records for the typed text, best match first
     * @param display     what the field shows for a chosen record
     */
    CodeField(String placeholder, double width, String codeColumn, String codeTitle, String nameColumn, String nameTitle,
              Function<String, List<JsonObject>> search, Function<JsonObject, String> display) {
        this.codeColumn = codeColumn;
        this.search = search;
        this.display = display;
        setPromptText(placeholder);
        setMinWidth(width);
        setMaxWidth(width);
        getStyleClass().add("entry-field");
        Ui.upperCase(this);
        buildTable(codeTitle, nameColumn, nameTitle);
        textProperty().addListener((property, before, text) -> {
            if (!settingText) {
                typed(text);
            }
        });
        addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
        focusedProperty().addListener((property, before, focused) -> {
            if (focused && !typing) { // opening the table can take the focus away for a moment
                selectAll();
            } else if (!focused) {
                left();
            }
        });
    }

    private void buildTable(String codeTitle, String nameColumn, String nameTitle) {
        table.getColumns().add(column(nameTitle, nameColumn, 180));
        table.getColumns().add(column(codeTitle, codeColumn, 90));
        table.setPrefSize(290, TABLE_HEIGHT);
        table.setFocusTraversable(false);
        table.setPlaceholder(new Label("-"));
        table.getStyleClass().add("code-table");
        table.setStyle("-fx-font-family: '" + Ui.screenFont() + "';");
        table.setRowFactory(view -> {
            TableRow<JsonObject> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (!row.isEmpty()) {
                    choose(row.getItem());
                    whenDone.run();
                }
            });
            return row;
        });
        popup.getContent().add(table);
        popup.setAutoHide(true);
    }

    private static TableColumn<JsonObject, String> column(String title, String field, double width) {
        TableColumn<JsonObject, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(Json.textOrEmpty(cell.getValue(), field)));
        column.setPrefWidth(width);
        column.setSortable(false);
        return column;
    }

    /** @param action what follows when the field is finished: the cursor goes to the next one */
    void setWhenDone(Runnable action) {
        whenDone = action;
    }

    /** @param value false when a code is only chosen with Enter or the mouse */
    void setChoosesAtOnce(boolean value) {
        choosesAtOnce = value;
    }

    void setWhenChosen(Runnable action) {
        whenChosen = action;
    }

    JsonObject getChosen() {
        return chosen;
    }

    /** The text as typed, when nothing was chosen. */
    String getTyped() {
        return chosen == null ? getText().trim() : "";
    }

    /** Shows this record, or an empty field for null. */
    void setChosen(JsonObject record) {
        chosen = record;
        typing = false;
        popup.hide();
        show(record == null ? "" : display.apply(record));
    }

    private void show(String text) {
        settingText = true;
        setText(text);
        settingText = false;
    }

    private void choose(JsonObject record) {
        setChosen(record);
        whenChosen.run();
    }

    private void typed(String text) {
        String code = Json.code(text);
        chosen = null;
        typing = !code.isEmpty();
        if (!typing) {
            popup.hide();
            whenChosen.run();
            return;
        }
        List<JsonObject> matches = search.apply(code);
        List<JsonObject> startingWith = matches.stream().filter(record -> Json.code(record, codeColumn).startsWith(code)).collect(Collectors.toList());
        if (choosesAtOnce && startingWith.size() == 1 && Json.code(startingWith.get(0), codeColumn).equals(code)) {
            // After the key is handled, so the letter does not land in the next field
            Platform.runLater(() -> {
                choose(startingWith.get(0));
                whenDone.run();
            });
            return;
        }
        table.getItems().setAll(matches);
        table.getSelectionModel().selectFirst();
        showPopup();
    }

    private void showPopup() {
        Bounds place = localToScreen(getBoundsInLocal());
        if (!popup.isShowing() && place != null && getScene() != null) {
            popup.show(this, place.getMinX(), place.getMaxY() + 4);
        }
    }

    private void keyPressed(KeyEvent event) {
        if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
            if (!popup.isShowing()) {
                table.getItems().setAll(search.apply(""));
                showPopup();
            }
            if (event.getCode() == KeyCode.DOWN) {
                table.getSelectionModel().selectNext();
            } else {
                table.getSelectionModel().selectPrevious();
            }
            table.scrollTo(table.getSelectionModel().getSelectedIndex());
            event.consume();
        } else if (event.getCode() == KeyCode.ESCAPE) {
            popup.hide();
        } else if (event.getCode() == KeyCode.ENTER) {
            chooseSelected();
            whenDone.run();
            event.consume();
        }
    }

    private void chooseSelected() {
        JsonObject selected = table.getSelectionModel().getSelectedItem();
        if (popup.isShowing() && selected != null) {
            choose(selected);
        }
    }

    /** Leaving the field with Tab or the mouse also takes the selected row. */
    private void left() {
        if (typing) {
            chooseSelected();
        }
        popup.hide();
    }
}
