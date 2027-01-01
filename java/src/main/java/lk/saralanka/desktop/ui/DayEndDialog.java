package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.event.ActionEvent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.time.LocalDate;

/** The end of day process: moves the day's sales to the history. */
class DayEndDialog extends Dialog<Void> {

    private final Session session;
    private final Runnable whenDone;
    private final Label systemDate = new Label();
    private final DatePicker date = new DatePicker(LocalDate.now());
    private final Label note = new Label();
    private final Button confirm;

    /** @param whenDone called after the day was moved; the cashier logs in again for the next day */
    DayEndDialog(Window owner, Session session, Runnable whenDone) {
        this.session = session;
        this.whenDone = whenDone;
        initOwner(owner);
        setTitle(Texts.tr("දින අවසාන ක්‍රියාවලිය"));
        ButtonType confirmType = new ButtonType(Texts.tr("දවස අවසන් කරන්න"), ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(confirmType, Ui.cancelButton());
        getDialogPane().setStyle("-fx-font-family: '" + Ui.fontFamily() + "';");
        date.setEditable(false);
        note.setWrapText(true);
        note.setMaxWidth(360);
        getDialogPane().setContent(new VBox(12, FormPage.wrapped(Texts.tr("තෝරාගත් දිනයේ සියලුම විකුණුම් පරණ වාර්තා වලට මාරු වේ. මෙය ආපසු හැරවිය නොහැක."), "error-box"),
            systemDate, Ui.label(Texts.tr("අවසන් කරන දිනය"), "strong-text"), date, note));
        getDialogPane().setPrefWidth(460);
        session.run(() -> session.request("GET", "/settings", null).getObject(), setting -> systemDate.setText(Texts.tr("පද්ධති දිනය") + ": "
            + Json.textOrEmpty(setting, "value")), problem -> systemDate.setText(""));
        confirm = (Button) getDialogPane().lookupButton(confirmType);
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume(); // the window stays open until the server has answered
            process();
        });
    }

    private void process() {
        String day = date.getValue().toString();
        if (!Ui.confirm(getDialogPane().getScene().getWindow(), Texts.tr("මෙම දිනයේ විකුණුම් පරණ වාර්තා වලට මාරු කරන්නද?") + "\n\n" + day + "\n\n" + Texts.tr("මෙය ආපසු හැරවිය නොහැක."))) {
            return;
        }
        confirm.setDisable(true);
        note.setText(Texts.tr("මඳක් රැඳී සිටින්න..."));
        // After the lines entered a moment ago: they belong to this day
        session.save(() -> session.request("POST", "/sales/process-day", Json.object("date", day)).getObject(), this::processed, problem -> {
            confirm.setDisable(false);
            note.setText(problem.getMessage());
        });
    }

    private void processed(JsonObject answer) {
        confirm.setDisable(false);
        if (!Json.isTrue(answer, "success")) {
            note.setText(Json.textOrEmpty(answer, "message"));
            return;
        }
        Window owner = getOwner();
        setResult(null);
        close();
        Ui.message(owner, Json.textOrEmpty(answer, "message"));
        whenDone.run();
    }
}
