package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.ApiResponse;
import lk.saralanka.desktop.data.Json;

/** The login page. */
public class LoginView extends FormPage {

    private final Session session;
    private final Settings settings;
    private final Runnable whenLoggedIn;
    private final TextField user = new TextField();
    private final PasswordField password = new PasswordField();
    private final PasswordField password2 = new PasswordField();
    private final CheckBox remember = new CheckBox("Remember me");
    private final Button button = Ui.button(Texts.tr("පිවිසෙන්න"), this::logIn, "primary-button");

    /** @param showRegister opens the page for a new login */
    public LoginView(Session session, Settings settings, Runnable whenLoggedIn, Runnable showRegister) {
        super(Shop.name(), Texts.tr("තොග කළමනාකරණ පද්ධතිය") + "\nVegetable & Fruit Stock System");
        this.session = session;
        this.settings = settings;
        this.whenLoggedIn = whenLoggedIn;
        user.setPromptText("Enter your user ID");
        password.setPromptText("Enter your password");
        password2.setPromptText("Enter your second password");
        user.setText(settings.get(Settings.REMEMBERED_USER, ""));
        remember.setSelected(!user.getText().isEmpty());
        button.setDefaultButton(true);
        button.setMaxWidth(Double.MAX_VALUE);
        Button register = Ui.button(Texts.tr("ලියාපදිංචි වන්න"), showRegister);
        register.setMaxWidth(Double.MAX_VALUE);
        addErrorBox();
        add(Ui.label(Texts.tr("පරිශීලක නාමය / User ID"), "form-label"), user, Ui.label(Texts.tr("මුරපදය / Password"), "form-label"), password,
            Ui.label(Texts.tr("මුරපදය / Password") + " 2", "form-label"), password2, remember, button, register);
    }

    /** Puts the cursor in the first empty field. */
    public void start() {
        (user.getText().isEmpty() ? user : password).requestFocus();
    }

    private void logIn() {
        showError(null);
        button.setDisable(true);
        JsonObject body = Json.object("user_id", user.getText().trim(), "password", password.getText(), "password2", password2.getText());
        session.run(() -> session.request("POST", "/login", body), this::loggedIn, error -> {
            button.setDisable(false);
            showError(error.getMessage());
        });
    }

    private void loggedIn(ApiResponse answer) {
        button.setDisable(false);
        String token = Json.text(answer.getObject(), "token");
        if (token == null) {
            showError("Invalid credentials");
            return;
        }
        settings.set(Settings.REMEMBERED_USER, remember.isSelected() ? user.getText().trim() : null);
        session.logIn(token, Json.child(answer.getObject(), "user"));
        whenLoggedIn.run();
    }
}
