package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;
import lk.saralanka.desktop.data.MultipartBody;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** A window to add or change one customer, item or supplier. It stays open until the server has saved the record. */
class RecordForm {

    private static final double FIELD_WIDTH = 330;
    private static final double PICTURE_SIZE = 40;

    private final Session session;
    private final JsonObject record;
    private final Stage stage = new Stage();
    private final GridPane grid = new GridPane();
    private final Label error = new Label();
    private final Map<String, Supplier<String>> values = new LinkedHashMap<>();
    private final List<String> required = new ArrayList<>();
    private final Map<String, File> pictures = new LinkedHashMap<>();
    private Supplier<String> check = () -> null;

    /** @param record the record to change, or null for a new one */
    RecordForm(Window owner, Session session, String title, JsonObject record) {
        this.session = session;
        this.record = record;
        grid.setHgap(14);
        grid.setVgap(10);
        error.getStyleClass().add("master-error");
        error.setWrapText(true);
        error.setMaxWidth(FIELD_WIDTH * 1.6);
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(title);
    }

    // ------------------------------------------------------------------ fields

    /** Adds a row for a field; a required one is marked with a star. */
    private void addRow(String label, Node control, boolean isRequired) {
        addRow(isRequired && !label.endsWith("*") ? label + " *" : label, control);
    }

    /** Adds a row with a label and any control. */
    void addRow(String label, Node control) {
        grid.addRow(grid.getRowCount(), Ui.label(label, "form-label"), control);
    }

    /** A value that is sent but not shown. */
    void addValue(String field, Supplier<String> value) {
        values.put(field, value);
    }

    private void addValue(String field, Supplier<String> value, boolean isRequired) {
        values.put(field, value);
        if (isRequired) {
            required.add(field);
        }
    }

    TextField addText(String field, String label, boolean isRequired) {
        TextField text = Ui.field("", FIELD_WIDTH);
        text.setText(Json.textOrEmpty(record, field));
        addValue(field, text::getText, isRequired);
        addRow(label, text, isRequired);
        return text;
    }

    void addLongText(String field, String label, boolean isRequired) {
        TextArea text = new TextArea(Json.textOrEmpty(record, field));
        text.setPrefRowCount(3);
        text.setPrefWidth(FIELD_WIDTH);
        text.setWrapText(true);
        addValue(field, text::getText, isRequired);
        addRow(label, text, isRequired);
    }

    void addDate(String field, String label, boolean isRequired) {
        DatePicker date = Ui.datePicker(null);
        String saved = Json.textOrEmpty(record, field);
        date.setValue(date.getConverter().fromString(saved.length() > 10 ? saved.substring(0, 10) : saved));
        addValue(field, () -> Ui.dateOf(date), isRequired);
        addRow(label, date, isRequired);
    }

    /** A picture from this computer. Without a new one, the saved picture stays. */
    void addPicture(String field, String label, String folder) {
        ImageView view = new ImageView();
        view.setFitWidth(PICTURE_SIZE);
        view.setFitHeight(PICTURE_SIZE);
        view.setPreserveRatio(true);
        Label name = Ui.label("");
        Button choose = Ui.button(Texts.tr("ගොනුවක් තෝරන්න..."), () -> {
            FileChooser chooser = new FileChooser();
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JPG, PNG", "*.jpg", "*.jpeg", "*.png", "*.JPG", "*.JPEG", "*.PNG"));
            File file = chooser.showOpenDialog(stage);
            if (file != null) {
                pictures.put(field, file);
                name.setText(file.getName());
                view.setImage(new Image(file.toURI().toString(), PICTURE_SIZE, PICTURE_SIZE, true, true));
            }
        });
        String saved = Json.textOrEmpty(record, field);
        if (!saved.isEmpty()) {
            ServerPicture.load(session, folder, saved, PICTURE_SIZE, image -> {
                if (!pictures.containsKey(field)) {
                    view.setImage(image);
                }
            });
        }
        HBox box = new HBox(10, choose, view, name);
        box.setAlignment(Pos.CENTER_LEFT);
        addRow(label, box);
    }

    /** @param newCheck returns what is wrong with the entries, or null */
    void setCheck(Supplier<String> newCheck) {
        check = newCheck;
    }

    void showError(String message) {
        error.setText(message == null ? "" : message);
        stage.sizeToScene();
    }

    // ------------------------------------------------------------------ window

    /**
     * Shows the window.
     *
     * @param replaces true when the server expects PUT; files can only be sent with POST, so the method goes with the form
     */
    void show(String address, boolean replaces, Runnable whenSaved) {
        Button save = Ui.button(Texts.tr(record == null ? "එක් කරන්න" : "යාවත්කාලීන කරන්න"), () -> { }, "primary-button");
        save.setDefaultButton(true);
        save.setOnAction(event -> save(save, address, replaces, whenSaved));
        Button cancel = Ui.button(Texts.tr("අවලංගු කරන්න"), stage::close);
        cancel.setCancelButton(true);
        HBox buttons = new HBox(10, save, cancel);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox page = new VBox(Ui.label(stage.getTitle(), "master-title"), grid, error, buttons);
        page.getStyleClass().add("record-form");
        page.setStyle("-fx-font-family: '" + Ui.screenFont() + "';");
        Scene scene = new Scene(page);
        scene.getStylesheets().addAll(stage.getOwner().getScene().getStylesheets());
        stage.setScene(scene);
        stage.show();
    }

    private void save(Button button, String address, boolean replaces, Runnable whenSaved) {
        boolean isIncomplete = required.stream().anyMatch(field -> values.get(field).get().trim().isEmpty());
        String problem = isIncomplete ? Texts.tr("කරුණාකර අවශ්‍ය ක්ෂේත්‍ර පුරවන්න") : check.get();
        showError(problem);
        if (problem != null) {
            return;
        }
        Map<String, String> entered = new LinkedHashMap<>();
        values.forEach((field, value) -> entered.put(field, value.get()));
        if (replaces) {
            entered.put("_method", "PUT");
        }
        Map<String, File> files = Map.copyOf(pictures);
        button.setDisable(true);
        session.save(() -> session.upload(address, body(entered, files)), answer -> {
            stage.close();
            whenSaved.run();
        }, refused -> {
            button.setDisable(false);
            showError(refused.getMessage());
        });
    }

    private static MultipartBody body(Map<String, String> entered, Map<String, File> files) {
        MultipartBody body = new MultipartBody();
        entered.forEach(body::addText);
        files.forEach((field, file) -> {
            try {
                body.addFile(field, file.getName(), Files.readAllBytes(file.toPath()));
            } catch (IOException e) {
                throw new UncheckedIOException(Texts.tr("පින්තූරය කියවිය නොහැක:") + " " + file.getName(), e);
            }
        });
        return body;
    }
}
