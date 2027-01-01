package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A table of records. It is as high as its rows, so the page scrolls instead of the table; long lists can scroll themselves.
 * Rows can have tick boxes.
 */
class RecordTable extends TableView<JsonObject> {

    private static final double ROW_HEIGHT = 40;
    private static final double HEADER_HEIGHT = 46;
    private static final double TICK_WIDTH = 44;
    /** The part of its width a column keeps on a narrow screen; numbers must never be cut. */
    private static final double SMALLEST_TEXT = 0.5;
    private static final double SMALLEST_NUMBER = 0.75;
    private static final String FULL_HEIGHT = "full-height";

    private static final String MARKED = "marked-row";

    private final Set<Long> ticked = new LinkedHashSet<>();
    private final CheckBox tickAll = new CheckBox();
    /** The record that is being changed, or null. */
    private Long marked;
    private Consumer<JsonObject> whenClicked = record -> { };
    private Runnable whenRightClicked = () -> { };

    RecordTable(String... styleClasses) {
        getStyleClass().addAll("record-table", FULL_HEIGHT);
        getStyleClass().addAll(styleClasses);
        setFixedCellSize(ROW_HEIGHT);
        setColumnResizePolicy(CONSTRAINED_RESIZE_POLICY);
        setSelectionModel(null);
        setFocusTraversable(false);
        setPlaceholder(new Label(Texts.tr("වාර්තා නොමැත.")));
        setRowFactory(view -> row());
        show(List.of());
    }

    /** For long lists: the table takes the free space and scrolls itself. Only the rows that can be seen are built. */
    void setScrolling() {
        getStyleClass().remove(FULL_HEIGHT);
        setMinHeight(0);
        setPrefHeight(USE_COMPUTED_SIZE);
        setMaxHeight(Double.MAX_VALUE);
    }

    private TableRow<JsonObject> row() {
        TableRow<JsonObject> row = new TableRow<>() {
            @Override
            protected void updateItem(JsonObject record, boolean empty) {
                super.updateItem(record, empty);
                getStyleClass().remove(MARKED);
                if (!empty && record != null && marked != null && Json.id(record) == marked) {
                    getStyleClass().add(MARKED);
                }
            }
        };
        row.setOnMouseClicked(event -> {
            if (row.isEmpty()) {
                return;
            }
            if (event.getButton() == MouseButton.SECONDARY) {
                ticked.add(Json.id(row.getItem()));
                showTicks();
                whenRightClicked.run();
            } else {
                whenClicked.accept(row.getItem());
            }
        });
        return row;
    }

    // ------------------------------------------------------------------ columns

    /** Adds a column that shows a field as it is. */
    TableColumn<JsonObject, String> addColumn(String title, double width, String field) {
        return addColumn(title, width, record -> Json.textOrEmpty(record, field));
    }

    /** Adds a column with its texts at the right side, so numbers stand below each other. On a narrow screen other columns shrink first. */
    void addNumberColumn(String title, double width, Function<JsonObject, String> text) {
        TableColumn<JsonObject, String> column = addColumn(title, width, text);
        column.setMinWidth(width * SMALLEST_NUMBER);
        column.getStyleClass().add("number-column");
    }

    TableColumn<JsonObject, String> addColumn(String title, double width, Function<JsonObject, String> text) {
        TableColumn<JsonObject, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(text.apply(cell.getValue())));
        column.setPrefWidth(width);
        column.setMinWidth(width * SMALLEST_TEXT);
        column.setSortable(false);
        getColumns().add(column);
        return column;
    }

    /** Adds a column with a button or another control in every row. */
    TableColumn<JsonObject, JsonObject> addControls(String title, double width, Function<JsonObject, Node> control) {
        TableColumn<JsonObject, JsonObject> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue()));
        column.setCellFactory(view -> new TableCell<>() {
            @Override
            protected void updateItem(JsonObject record, boolean empty) {
                super.updateItem(record, empty);
                setGraphic(empty || record == null ? null : control.apply(record));
                setAlignment(Pos.CENTER);
            }
        });
        column.setMinWidth(width);
        column.setMaxWidth(width);
        column.setSortable(false);
        getColumns().add(column);
        return column;
    }

    /** Adds the column with the tick boxes. */
    void addTicks() {
        TableColumn<JsonObject, JsonObject> column = addControls("", TICK_WIDTH, record -> {
            CheckBox box = new CheckBox();
            box.setFocusTraversable(false);
            box.setSelected(ticked.contains(Json.id(record)));
            box.setOnAction(event -> tick(record, box.isSelected()));
            return box;
        });
        tickAll.setFocusTraversable(false);
        tickAll.setOnAction(event -> {
            getItems().forEach(record -> setTicked(Json.id(record), tickAll.isSelected()));
            showTicks();
        });
        column.setGraphic(tickAll);
    }

    void setWhenClicked(Consumer<JsonObject> action) {
        whenClicked = action;
    }

    /** @param action called after the row that was clicked got its tick */
    void setWhenRightClicked(Runnable action) {
        whenRightClicked = action;
    }

    // ------------------------------------------------------------------ rows and ticks

    /** Shows these records. Records that are still there keep their ticks. */
    final void show(List<JsonObject> records) {
        if (!records.isEmpty() && records.equals(new ArrayList<>(getItems()))) {
            return;
        }
        ticked.retainAll(records.stream().map(Json::id).collect(Collectors.toSet()));
        getItems().setAll(records);
        if (getStyleClass().contains(FULL_HEIGHT)) {
            double height = HEADER_HEIGHT + Math.max(1, records.size()) * ROW_HEIGHT;
            setMinHeight(height);
            setPrefHeight(height);
            setMaxHeight(height);
        }
        showTicks();
    }

    private void setTicked(long id, boolean selected) {
        if (selected) {
            ticked.add(id);
        } else {
            ticked.remove(id);
        }
    }

    private void tick(JsonObject record, boolean selected) {
        setTicked(Json.id(record), selected);
        tickAll.setSelected(!getItems().isEmpty() && getTicked().size() == getItems().size());
    }

    /** Marks the row of the record that is being changed; null marks none. */
    void setMarked(Long id) {
        marked = id;
        refresh();
    }

    /** Ticks the record, or takes its tick away. */
    void toggle(JsonObject record) {
        tick(record, !ticked.contains(Json.id(record)));
        refresh();
    }

    void clearTicks() {
        ticked.clear();
        showTicks();
    }

    private void showTicks() {
        tickAll.setSelected(!getItems().isEmpty() && getTicked().size() == getItems().size());
        refresh();
    }

    List<JsonObject> getTicked() {
        return getItems().stream().filter(record -> ticked.contains(Json.id(record))).collect(Collectors.toList());
    }
}
