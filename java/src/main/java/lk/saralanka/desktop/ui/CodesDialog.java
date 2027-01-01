package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.stream.Collectors;

/** Asks for a new supplier and/or customer code for several lines. The result has only the codes that were entered. */
class CodesDialog extends Dialog<JsonObject> {

    private static final double WIDTH = 320;

    private final TextField supplier = Ui.upperCase(Ui.field(Texts.tr("වෙනස් නොකරන්නේ නම් හිස්ව තබන්න"), WIDTH));
    private final TextField customer = Ui.upperCase(Ui.field(Texts.tr("වෙනස් නොකරන්නේ නම් හිස්ව තබන්න"), WIDTH));

    CodesDialog(Window owner, List<JsonObject> lines) {
        initOwner(owner);
        setTitle(Texts.tr("කේත වෙනස් කරන්න"));
        setHeaderText(Texts.tr("සැපයුම්කරු") + ": " + listOf(lines, "supplier_code") + "\n" + Texts.tr("භාණ්ඩය") + ": " + listOf(lines, "item_name") + "\n" + Texts.tr("ගනුදෙනුකරු") + ": " + listOf(lines, "customer_code")
            + "\n" + Texts.tr("තෝරාගත් පේළි") + ": " + lines.size());
        getDialogPane().setStyle("-fx-font-family: '" + Ui.fontFamily() + "';");
        ButtonType okType = Ui.okButton();
        getDialogPane().getButtonTypes().addAll(okType, Ui.cancelButton());
        getDialogPane().setContent(new VBox(8, Ui.label(Texts.tr("නව සැපයුම්කරු කේතය")), supplier, Ui.label(Texts.tr("නව පාරිභෝගික කේතය")), customer));
        Node ok = getDialogPane().lookupButton(okType);
        ok.disableProperty().bind(supplier.textProperty().isEmpty().and(customer.textProperty().isEmpty()));
        setResultConverter(button -> button == okType ? codes() : null);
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
