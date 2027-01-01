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
import lk.saralanka.desktop.data.Json;

import java.time.LocalDate;

/** The end of day process: moves the day's sales to the history. */
class DayEndDialog extends Dialog<Void> {

    private final Session session;
    private final Runnable whenDone;
    private final DatePicker date = new DatePicker(LocalDate.now());
    private final Label note = new Label();
    private final Button confirm;

    /** @param whenDone called after the day was moved; the cashier logs in again for the next day */
    DayEndDialog(Window owner, Session session, Runnable whenDone) {
        this.session = session;
        this.whenDone = whenDone;
        initOwner(owner);
        setTitle("Day Process");
        ButtonType confirmType = new ButtonType("Confirm Process", ButtonBar.ButtonData.OK_DONE);
        getDialogPane().getButtonTypes().addAll(confirmType, ButtonType.CANCEL);
        getDialogPane().setStyle("-fx-font-family: '" + Ui.fontFamily() + "';");
        date.setEditable(false);
        note.setWrapText(true);
        note.setMaxWidth(360);
        getDialogPane().setContent(new VBox(12, new Label("Select the date for which sales data will be moved to the history table."), new Label("Select Date:"), date, note));
        confirm = (Button) getDialogPane().lookupButton(confirmType);
        confirm.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume(); // the window stays open until the server has answered
            process();
        });
    }

    private void process() {
        String day = date.getValue().toString();
        if (!Ui.confirm(getDialogPane().getScene().getWindow(), "Are you sure you want to move all sales data for " + day + " to history? This action cannot be undone.")) {
            return;
        }
        confirm.setDisable(true);
        note.setText("Processing...");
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
