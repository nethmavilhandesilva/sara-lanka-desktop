package lk.saralanka.desktop.ui;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.data.RemoteApi;

import java.io.IOException;

/** Two cashiers: switches the connection for a second computer on and off and shows its code. */
public class ShareView extends FormPage {

    /** What the page needs from the program. */
    public interface Sharing {

        boolean isOn();

        String getCode();

        /** Throws IOException when the connection cannot be started. */
        void set(boolean on) throws IOException;
    }

    private final Sharing sharing;
    private final Button button = Ui.button("", this::change, "primary-button");
    private final TextField code = new TextField();
    private final Label address = FormPage.wrapped("", "form-label");
    private final VBox details = new VBox(10);

    public ShareView(Sharing sharing, Runnable back) {
        super("අයකැමියන් දෙදෙනෙක් / Two cashiers",
            "Both computers use the same unprinted bills, kept on this computer. This computer must be on while the other one is used.");
        this.sharing = sharing;
        code.setEditable(false);
        code.setStyle("-fx-font-size: 26px; -fx-font-weight: bold; -fx-alignment: center;");
        details.getChildren().addAll(FormPage.wrapped("On the second computer: install the same program, choose \"Second computer\" on the first page, "
            + "and type this code:", "form-subtitle"), code, address, FormPage.wrapped("If Windows asks about the firewall, press \"Allow access\".", "form-subtitle"));
        button.setMaxWidth(Double.MAX_VALUE);
        add(button, details);
        addErrorBox();
        add(Ui.button("← Back to billing", back));
        show();
    }

    private void show() {
        Ui.setShown(details, sharing.isOn());
        code.setText(sharing.getCode());
        address.setText("If it does not find this computer by itself, also type this address: " + String.join("  or  ", RemoteApi.ownAddresses()));
        button.setText(sharing.isOn() ? "Switch off the connection" : "Switch on the connection");
    }

    private void change() {
        showError(null);
        try {
            sharing.set(!sharing.isOn());
        } catch (IOException e) {
            showError("The connection could not be started: " + e.getMessage());
        }
        show();
    }
}
