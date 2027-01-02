package lk.saralanka.desktop.ui;

import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** A list to choose from that can be searched: only the entries with the typed letters are shown. Used by the filters of the reports. */
class ChoiceField extends StackPane {

    private static final double WIDTH = 230;
    private static final double LIST_WIDTH = 320;
    private static final double ROW_HEIGHT = 32;
    private static final int FEWEST_ROWS = 2;
    private static final int MOST_ROWS = 10;

    /** One entry of the list. */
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

    private final ObservableList<Choice> items = FXCollections.observableArrayList();
    private final TextField field = new TextField();
    private final ListView<Choice> list = new ListView<>();
    private final Popup popup = new Popup();
    private Choice chosen;
    private boolean typing;
    private boolean settingText;
    private Runnable whenChosen = () -> { };

    /** @param noChoice the text of the first entry, which stands for no choice */
    ChoiceField(String noChoice) {
        chosen = new Choice("", noChoice);
        items.add(chosen);
        field.setText(noChoice);
        Region arrow = new Region();
        arrow.getStyleClass().add("choice-arrow");
        arrow.setMouseTransparent(true);
        StackPane.setAlignment(arrow, Pos.CENTER_RIGHT);
        getStyleClass().add("choice-field");
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        getChildren().addAll(field, arrow);
        buildList();

        // Codes have capital letters, so small ones are changed while typing; the names in the list stay as they are
        field.setTextFormatter(new TextFormatter<>(change -> {
            if (!settingText) {
                change.setText(change.getText().toUpperCase(Locale.ROOT));
            }
            return change;
        }));
        field.textProperty().addListener((property, before, text) -> {
            if (!settingText) {
                typing = true;
                showMatches(text);
            }
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
        field.setOnMouseClicked(event -> {
            field.selectAll();
            showMatches("");
        });
        field.focusedProperty().addListener((property, before, focused) -> {
            if (!focused) {
                left();
            }
        });
        // The entries come from the server and may arrive after the first letters
        items.addListener((ListChangeListener<Choice>) change -> {
            if (popup.isShowing()) {
                showMatches(typing ? field.getText() : "");
            }
        });
    }

    private void buildList() {
        list.getStyleClass().add("choice-list");
        list.setStyle("-fx-font-family: '" + Ui.screenFont() + "';");
        list.setFixedCellSize(ROW_HEIGHT);
        list.setPrefWidth(LIST_WIDTH);
        list.setFocusTraversable(false);
        list.setCellFactory(view -> {
            ListCell<Choice> cell = new ListCell<>() {
                @Override
                protected void updateItem(Choice choice, boolean empty) {
                    super.updateItem(choice, empty);
                    setText(empty || choice == null ? "" : choice.text);
                }
            };
            cell.setOnMousePressed(event -> {
                if (!cell.isEmpty()) {
                    choose(cell.getItem());
                }
            });
            return cell;
        });
        popup.getContent().add(list);
        popup.setAutoHide(true);
    }

    ObservableList<Choice> getItems() {
        return items;
    }

    /** The code of the chosen entry, or an empty text. */
    String getCode() {
        if (typing) { // the button was pressed without leaving the field
            left();
        }
        return chosen.code;
    }

    /** @param action runs when another entry is chosen */
    void setWhenChosen(Runnable action) {
        whenChosen = action;
    }

    private void choose(Choice choice) {
        boolean isOther = choice != chosen;
        chosen = choice;
        typing = false;
        popup.hide();
        settingText = true;
        field.setText(choice.text);
        settingText = false;
        field.end();
        if (isOther) {
            whenChosen.run();
        }
    }

    private void showMatches(String typed) {
        list.getItems().setAll(matches(items, typed));
        list.setPrefHeight(Math.max(FEWEST_ROWS, Math.min(MOST_ROWS, list.getItems().size())) * ROW_HEIGHT + 4);
        list.getSelectionModel().clearSelection();
        if (typed.isEmpty()) {
            list.getSelectionModel().select(chosen);
        } else {
            list.getSelectionModel().selectFirst();
        }
        list.scrollTo(Math.max(0, list.getSelectionModel().getSelectedIndex()));
        Bounds place = localToScreen(getBoundsInLocal());
        if (!popup.isShowing() && place != null) {
            popup.show(this, place.getMinX(), place.getMaxY() + 2);
        }
    }

    /** The entries with the typed letters; those that start with them come first. */
    static List<Choice> matches(List<Choice> items, String typed) {
        String wanted = typed.trim().toLowerCase(Locale.ROOT);
        List<Choice> found = items.stream().filter(choice -> lower(choice).startsWith(wanted)).collect(Collectors.toList());
        items.stream().filter(choice -> !lower(choice).startsWith(wanted) && lower(choice).contains(wanted)).forEach(found::add);
        return found;
    }

    private static String lower(Choice choice) {
        return choice.text.toLowerCase(Locale.ROOT);
    }

    private void keyPressed(KeyEvent event) {
        if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
            if (!popup.isShowing()) {
                showMatches("");
            } else if (event.getCode() == KeyCode.DOWN) {
                list.getSelectionModel().selectNext();
            } else {
                list.getSelectionModel().selectPrevious();
            }
            list.scrollTo(Math.max(0, list.getSelectionModel().getSelectedIndex()));
            event.consume();
        } else if (event.getCode() == KeyCode.ESCAPE && popup.isShowing()) {
            choose(chosen);
            event.consume();
        } else if (event.getCode() == KeyCode.ENTER && popup.isShowing()) {
            chooseSelected();
            event.consume();
        }
    }

    /** Without a match the entry before stays chosen. */
    private void chooseSelected() {
        Choice selected = list.getSelectionModel().getSelectedItem();
        choose(selected == null ? chosen : selected);
    }

    /** Typed letters are not lost when the field is left with Tab or the mouse; an emptied field means no choice. */
    private void left() {
        if (typing && field.getText().trim().isEmpty()) {
            choose(items.get(0));
        } else if (typing) {
            chooseSelected();
        }
        popup.hide();
    }
}
