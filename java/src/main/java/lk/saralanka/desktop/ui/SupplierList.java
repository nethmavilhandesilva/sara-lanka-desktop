package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** The list of printed or unprinted supplier bills. Each entry has a supplier_code and, when printed, a supplier_bill_no. */
class SupplierList extends VBox {

    private static final double WIDTH = 200;
    private static final double SMALLEST_WIDTH = 130;

    private final TextField search = Ui.upperCase(new TextField());
    private final ListView<JsonObject> list = new ListView<>();
    private List<JsonObject> bills = List.of();
    private String chosen = "";
    private Consumer<JsonObject> whenRightClicked = bill -> { };

    /**
     * @param isDone printed or paid: shown in green, the others in amber
     * @param title  in Sinhala
     */
    SupplierList(boolean isDone, String title, Consumer<JsonObject> whenClicked) {
        getStyleClass().addAll("bill-list", "supplier-list", isDone ? "printed-bills" : "unprinted-bills");
        setMinWidth(SMALLEST_WIDTH);
        setPrefWidth(WIDTH);
        setMaxWidth(WIDTH);
        search.setPromptText(Texts.tr("සෙවීම"));
        search.textProperty().addListener((property, before, text) -> show());
        VBox head = new VBox(4, Ui.label(Texts.tr(title), "bill-list-title"), search);
        head.getStyleClass().add("bill-list-head");
        list.setFocusTraversable(false);
        list.setPlaceholder(new Label(Texts.tr("වාර්තා නොමැත.")));
        list.setCellFactory(view -> {
            ListCell<JsonObject> cell = new ListCell<>() {
                @Override
                protected void updateItem(JsonObject bill, boolean empty) {
                    super.updateItem(bill, empty);
                    setText(empty ? null : nameOf(bill));
                    getStyleClass().remove("chosen-bill");
                    if (!empty && nameOf(bill).equals(chosen)) {
                        getStyleClass().add("chosen-bill");
                    }
                }
            };
            cell.setOnMouseClicked(event -> {
                if (!cell.isEmpty()) {
                    (event.getButton() == MouseButton.SECONDARY ? whenRightClicked : whenClicked).accept(cell.getItem());
                }
            });
            return cell;
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(head, list);
    }

    private static String nameOf(JsonObject bill) {
        return nameOf(Json.textOrEmpty(bill, "supplier_code"), Json.textOrEmpty(bill, "supplier_bill_no"));
    }

    private static String nameOf(String supplier, String number) {
        return supplier + (number == null || number.isEmpty() ? "" : "-" + number);
    }

    /** Marks the bill that is on the screen; null for none. The number is null for an unprinted bill. */
    void setChosen(String supplier, String number) {
        chosen = supplier == null ? "" : nameOf(supplier, number);
        list.refresh();
    }

    void setWhenRightClicked(Consumer<JsonObject> action) {
        whenRightClicked = action;
    }

    void update(List<JsonObject> newBills) {
        bills = newBills;
        show();
    }

    private void show() {
        String text = search.getText().trim();
        List<JsonObject> matching = bills.stream().filter(bill -> nameOf(bill).toUpperCase().contains(text)).collect(Collectors.toList());
        if (!matching.equals(List.copyOf(list.getItems()))) {
            list.getItems().setAll(matching);
        }
    }
}
