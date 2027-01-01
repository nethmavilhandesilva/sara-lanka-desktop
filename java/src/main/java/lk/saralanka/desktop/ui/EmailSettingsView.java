package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.ApiResponse;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** Who gets the day-end report, the copies of the bills and the alerts about changed bills by email. */
class EmailSettingsView extends VBox implements Screen {

    private static final String ADDRESS = "/report-emails";
    private static final double WIDTH = 460;

    private final Session session;
    private final ListView<String> emails = new ListView<>();
    private final TextField input = Ui.field("name@gmail.com", WIDTH - 130);
    private final Label defaults = FormPage.wrapped(
        Texts.tr("තවම සුරැකී නැත – දැනට පද්ධතියේ පෙරනිමි ලිපින භාවිතා වේ. අවශ්‍ය ලිපින තබා \"සුරකින්න\" ඔබන්න."), "master-error");
    private final Label note = new Label();
    private final Button save = Ui.button(Texts.tr("සුරකින්න"), this::save, "primary-button");
    private final Button test = Ui.button(Texts.tr("පරීක්ෂණ ඊමේල් යවන්න"), this::sendTest);

    EmailSettingsView(Session session) {
        this.session = session;
        emails.setCellFactory(view -> new EmailCell());
        emails.setPlaceholder(new Label(Texts.tr("ලිපින නැත")));
        emails.setFocusTraversable(false);
        input.setOnAction(event -> add());
        note.setWrapText(true);
        HBox entry = new HBox(8, input, Ui.button(Texts.tr("එක් කරන්න"), this::add));
        Label info = FormPage.wrapped(Texts.tr("මෙම ලිපිනයන්ට ලැබේ") + ": " + Texts.tr("දින අවසන් ව්‍යාපාර වාර්තාව") + ", "
            + Texts.tr("ගනුදෙනුකරු / ගොවි බිල්පත් පිටපත්"), "form-label");
        VBox page = new VBox(12, Ui.label(Texts.tr("ඊමේල් සැකසුම්"), "master-title"), info, defaults, emails, entry, new HBox(10, save, test), note);
        page.setMaxWidth(WIDTH);
        getStyleClass().add("master-page");
        getChildren().add(page);
        Ui.setShown(defaults, false);
        setBusy(true);
    }

    private final class EmailCell extends ListCell<String> {
        @Override
        protected void updateItem(String email, boolean empty) {
            super.updateItem(email, empty);
            if (empty || email == null) {
                setGraphic(null);
                return;
            }
            HBox row = new HBox(8, Ui.label(email), Ui.spacer(), Ui.button("✕", () -> remove(email), "delete-button"));
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
        }
    }

    @Override
    public void start() {
        send(() -> session.request("GET", ADDRESS, null), "");
        input.requestFocus();
    }

    private void setBusy(boolean isBusy) {
        save.setDisable(isBusy);
        test.setDisable(isBusy);
    }

    private void show(JsonObject settings) {
        emails.getItems().clear();
        Json.array(settings, "emails").forEach(email -> emails.getItems().add(email.getAsString()));
        Ui.setShown(defaults, Json.isTrue(settings, "using_defaults"));
    }

    private void showNote(String text, boolean isGood) {
        note.setText(text);
        note.getStyleClass().setAll("label", isGood ? "master-note" : "master-error");
    }

    private void add() {
        String email = input.getText().trim().toLowerCase(Locale.ROOT);
        if (!email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            showNote(Texts.tr("නිවැරදි ඊමේල් ලිපිනයක් ඇතුළත් කරන්න"), false);
            return;
        }
        if (!emails.getItems().contains(email)) {
            emails.getItems().add(email);
            changed();
        }
        input.clear();
    }

    private void remove(String email) {
        emails.getItems().remove(email);
        changed();
    }

    /** A test email goes to the saved addresses, so the list must be saved first. */
    private void changed() {
        test.setDisable(true);
        showNote("", true);
    }

    private void save() {
        JsonObject body = Json.object("emails", List.copyOf(emails.getItems()));
        send(() -> session.request("POST", ADDRESS, body), Texts.tr("සුරැකිණි"));
    }

    private void sendTest() {
        setBusy(true);
        session.run(() -> session.request("POST", ADDRESS + "/test", null), answer -> {
            setBusy(false);
            showNote(answer.getMessage(), true);
        }, problem -> {
            setBusy(false);
            showNote(problem.getMessage(), false);
        });
    }

    private void send(Supplier<ApiResponse> request, String doneText) {
        setBusy(true);
        session.run(request, answer -> {
            setBusy(false);
            show(answer.getObject());
            showNote(doneText, true);
        }, problem -> {
            setBusy(false);
            showNote(problem.getMessage(), false);
        });
    }
}
