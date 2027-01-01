package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.Node;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

/** Asks how much the supplier is paid for a bill, in cash or by cheque. The result has the fields of the server's loan record. */
class PaymentDialog extends Dialog<JsonObject> {

    private static final double WIDTH = 320;
    private static final String CASH = "Cash";
    private static final String CHEQUE = "Cheque";

    private final ComboBox<String> type = new ComboBox<>();
    private final TextField amount = Ui.numeric(Ui.field("0.00", WIDTH));
    private final TextField bank = Ui.field(Texts.tr("උදා: BOC, NSB..."), WIDTH);
    private final TextField chequeNo = Ui.field("", WIDTH);
    private final DatePicker realizedDate = Ui.datePicker(null);

    /** @param bill the supplier and the number of the bill */
    PaymentDialog(Window owner, String bill, double total) {
        initOwner(owner);
        setTitle(Texts.tr("ගෙවීම් තහවුරු කිරීම"));
        type.getItems().addAll(CASH, CHEQUE);
        type.getSelectionModel().select(CASH);
        amount.setText(Ui.plainNumber(total));
        VBox cheque = new VBox(6, Ui.label(Texts.tr("බැංකුවේ නම:")), bank, Ui.label(Texts.tr("චෙක්පත් අංකය:")), chequeNo,
            Ui.label(Texts.tr("මාරු කළ යුතු දිනය (Realized Date):")), realizedDate);
        cheque.visibleProperty().bind(type.valueProperty().isEqualTo(CHEQUE));
        getDialogPane().setStyle("-fx-font-family: '" + Ui.screenFont() + "';");
        getDialogPane().setContent(new VBox(6, Ui.label(bill, "screen-title"), Ui.label(Texts.tr("ගෙවීමට ඇති මුදල") + ": Rs. " + Ui.money(total), "strong-text"), Ui.label(Texts.tr("ගෙවීම් ක්‍රමය:")), type, Ui.label(Texts.tr("මුදල (Amount):")), amount, cheque));
        ButtonType okType = Ui.okButton();
        getDialogPane().getButtonTypes().addAll(okType, Ui.cancelButton());
        Node ok = getDialogPane().lookupButton(okType);
        ok.disableProperty().bind(amount.textProperty().isEmpty());
        setResultConverter(button -> button == okType ? payment() : null);
        setOnShown(event -> Ui.focus(amount));
    }

    private JsonObject payment() {
        JsonObject payment = Json.object("loan_amount", Json.number(amount.getText()), "type", type.getValue());
        if (CHEQUE.equals(type.getValue())) {
            String date = Ui.dateOf(realizedDate);
            Json.merge(payment, Json.object("bank_name", bank.getText(), "cheque_no", chequeNo.getText(), "realized_date", date.isEmpty() ? null : date));
        }
        return payment;
    }
}
