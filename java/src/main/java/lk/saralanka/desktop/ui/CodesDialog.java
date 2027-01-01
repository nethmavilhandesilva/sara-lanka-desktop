package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.stream.Collectors;

/** Asks for a new supplier and/or customer code for several lines. The result has only the codes that were entered. */
class CodesDialog extends Dialog<JsonObject> {

    private static final double WIDTH = 320;

    private final TextField supplier = Ui.upperCase(Ui.field("e.g., SUP001 (leave empty to skip)", WIDTH));
    private final TextField customer = Ui.upperCase(Ui.field("e.g., CUST001 (leave empty to skip)", WIDTH));

    CodesDialog(Window owner, List<JsonObject> lines) {
        initOwner(owner);
        setTitle("Bulk Update Transactions");
        setHeaderText("Supplier: " + listOf(lines, "supplier_code") + "\nItem: " + listOf(lines, "item_name") + "\nCustomer: " + listOf(lines, "customer_code")
            + "\nSelected: " + lines.size());
        getDialogPane().setStyle("-fx-font-family: '" + Ui.fontFamily() + "';");
        getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        getDialogPane().setContent(new VBox(8, Ui.label("New Supplier Code (Optional)"), supplier, Ui.label("New Customer Code (Optional)"), customer));
        Node ok = getDialogPane().lookupButton(ButtonType.OK);
        ok.disableProperty().bind(supplier.textProperty().isEmpty().and(customer.textProperty().isEmpty()));
        setResultConverter(button -> button == ButtonType.OK ? codes() : null);
        setOnShown(event -> supplier.requestFocus());
    }

    private static String listOf(List<JsonObject> lines, String field) {
        return lines.stream().map(line -> Json.textOrEmpty(line, field)).distinct().collect(Collectors.joining(", "));
    }

    private JsonObject codes() {
        JsonObject codes = new JsonObject();
        if (!supplier.getText().trim().isEmpty()) {
            codes.addProperty("supplier_code", supplier.getText().trim());
        }
        if (!customer.getText().trim().isEmpty()) {
            codes.addProperty("customer_code", customer.getText().trim());
        }
        return codes;
    }
}
