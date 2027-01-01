package lk.saralanka.desktop.ui;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Texts;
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
        super(Texts.tr("අයකැමියන් දෙදෙනෙක්"),
            Texts.tr("පරිගණක දෙකම මෙම පරිගණකයේ ඇති මුද්‍රණය නොකළ බිල්පත් භාවිතා කරයි. අනෙක භාවිතා කරන විට මෙය ක්‍රියාත්මක විය යුතුය."));
        this.sharing = sharing;
        code.setEditable(false);
        code.setStyle("-fx-font-size: 26px; -fx-font-weight: bold; -fx-alignment: center;");
        details.getChildren().addAll(FormPage.wrapped(Texts.tr("දෙවන පරිගණකයේ: මෙම වැඩසටහනම ස්ථාපනය කර, පළමු පිටුවේ \"දෙවන පරිගණකය\" තෝරා මෙම කේතය ඇතුළත් කරන්න:"), "form-subtitle"), code, address, FormPage.wrapped(Texts.tr("Windows firewall ගැන ඇසුවොත් \"Allow access\" ඔබන්න."), "form-subtitle"));
        button.setMaxWidth(Double.MAX_VALUE);
        add(button, details);
        addErrorBox();
        add(Ui.button(Texts.tr("← බිල්පත් වෙත"), back));
        show();
    }

    private void show() {
        Ui.setShown(details, sharing.isOn());
        code.setText(sharing.getCode());
        address.setText(Texts.tr("මෙම පරිගණකය හමු නොවුණොත් මෙම ලිපිනයද ඇතුළත් කරන්න:") + " " + String.join(",  ", RemoteApi.ownAddresses()));
        button.setText(sharing.isOn() ? Texts.tr("සම්බන්ධතාවය අක්‍රිය කරන්න") : Texts.tr("සම්බන්ධතාවය සක්‍රිය කරන්න"));
    }

    private void change() {
        showError(null);
        try {
            sharing.set(!sharing.isOn());
        } catch (IOException e) {
            showError(Texts.tr("සම්බන්ධතාවය ආරම්භ කළ නොහැක:") + " " + e.getMessage());
        }
        show();
    }
}
