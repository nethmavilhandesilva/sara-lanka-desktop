package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

/** Makes a new login with two passwords. */
public class RegisterView extends FormPage {

    private final Session session;
    private final Runnable whenDone;
    private final TextField name = new TextField();
    private final TextField user = new TextField();
    private final TextField email = new TextField();
    private final PasswordField password = new PasswordField();
    private final PasswordField passwordAgain = new PasswordField();
    private final PasswordField password2 = new PasswordField();
    private final PasswordField password2Again = new PasswordField();
    private final Button button = Ui.button(Texts.tr("ලියාපදිංචි වන්න"), this::register, "primary-button");

    /** @param whenDone shows the login page again */
    public RegisterView(Session session, Runnable whenDone) {
        super(Shop.name(), Texts.tr("නව ගිණුමක් සාදන්න"));
        this.session = session;
        this.whenDone = whenDone;
        button.setDefaultButton(true);
        button.setMaxWidth(Double.MAX_VALUE);
        Button back = Ui.button(Texts.tr("← පිවිසුම් පිටුව"), whenDone);
        back.setMaxWidth(Double.MAX_VALUE);
        passwordAgain.setPromptText(Texts.tr("මුරපදය නැවත ඇතුළත් කරන්න"));
        password2Again.setPromptText(Texts.tr("මුරපදය නැවත ඇතුළත් කරන්න"));
        addErrorBox();
        add(Ui.label(Texts.tr("සම්පූර්ණ නම / Full Name"), "form-label"), name, Ui.label(Texts.tr("පරිශීලක නාමය / User ID"), "form-label"), user,
            Ui.label(Texts.tr("ඊමේල් / Email"), "form-label"), email, Ui.label(Texts.tr("මුරපදය / Password"), "form-label"), password, passwordAgain,
            Ui.label(Texts.tr("මුරපදය / Password") + " 2", "form-label"), password2, password2Again, button, back);
    }

    /** Puts the cursor in the first field. */
    public void start() {
        name.requestFocus();
    }

    private void register() {
        if (!password.getText().equals(passwordAgain.getText()) || !password2.getText().equals(password2Again.getText())) {
            showError(Texts.tr("මුරපද සමාන නැත"));
            return;
        }
        showError(null);
        button.setDisable(true);
        JsonObject body = Json.object("name", name.getText().trim(), "user_id", user.getText().trim(), "email", email.getText().trim(),
            "password", password.getText(), "password_confirmation", passwordAgain.getText(), "password2", password2.getText(),
            "password2_confirmation", password2Again.getText());
        session.run(() -> session.request("POST", "/register", body), answer -> {
            Ui.message(Ui.windowOf(this), Texts.tr("ගිණුම සාදන ලදී. දැන් පිවිසිය හැක."));
            whenDone.run();
        }, problem -> {
            button.setDisable(false);
            showError(problem.getMessage());
        });
    }
}
