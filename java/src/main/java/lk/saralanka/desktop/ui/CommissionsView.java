package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.ApiResponse;
import lk.saralanka.desktop.data.Json;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The commission of each supplier: an amount for every kg, or a percentage of the sale. The server applies a change to the
 * sales that are not on a printed supplier bill yet.
 */
class CommissionsView extends HBox implements Screen {

    private static final String ADDRESS = "/supplier-commissions";
    private static final String PER_KG = "Q";
    private static final String PERCENT = "S";
    private static final double BUTTON_WIDTH = 150;

    private final Session session;
    private List<JsonObject> commissions = List.of();
    /** The commission that is being changed, or null for a new one. */
    private JsonObject selected;
    private boolean saving;

    private final TextField code = Ui.upperCase(Ui.field("", 140));
    private final TextField name = Ui.upperCase(Ui.field("", 150));
    private final TextField shortKey = Ui.upperCase(Ui.field("", 90));
    private final TextField value = Ui.numeric(Ui.field("", 110));
    private final RadioButton perKg = new RadioButton(Texts.tr("බර මත"));
    private final RadioButton percent = new RadioButton(Texts.tr("විකුණුම් මත"));
    private final Label unit = Ui.label("", "strong-text");
    private final Label note = Ui.label("");
    private final RecordTable table = new RecordTable();
    private final Button add = sideButton("එකතු", this::save);
    private final Button change = sideButton("වෙනස් කරන්න", this::save);
    private final Button delete = sideButton("මකන්න", this::delete);

    /** @param close leaves the screen */
    CommissionsView(Session session, Runnable close) {
        this.session = session;
        ToggleGroup type = new ToggleGroup();
        perKg.setToggleGroup(type);
        percent.setToggleGroup(type);
        type.selectedToggleProperty().addListener((property, before, chosen) -> {
            unit.setText(unitOf(type()));
            value.requestFocus();
        });
        buildTable();
        HBox names = row(Ui.label(Texts.tr("කෙ නම"), "strong-text"), code, Ui.label(Texts.tr("නම"), "strong-text"), name,
            Ui.label(Texts.tr("කෙ අකුර"), "strong-text"), shortKey);
        VBox form = new VBox(12, names, row(perKg, percent, value, unit), note, table);
        HBox.setHgrow(form, Priority.ALWAYS);
        VBox buttons = new VBox(8, add, change, delete, sideButton("ආපසු", this::clear), sideButton("අවසන්", close));
        HBox content = new HBox(14, form, buttons);
        VBox.setVgrow(content, Priority.ALWAYS);
        VBox panel = Ui.panel(Texts.tr("සැපයුම්කරු කොමිස්"), content);
        panel.getStyleClass().add("commission-panel");
        HBox.setHgrow(panel, Priority.ALWAYS);
        getStyleClass().add("master-page");
        getChildren().add(panel);
        code.textProperty().addListener((property, before, text) -> showMatching());
        code.setOnAction(event -> name.requestFocus());
        name.setOnAction(event -> shortKey.requestFocus());
        shortKey.setOnAction(event -> value.requestFocus());
        value.setOnAction(event -> save());
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                clear();
            }
        });
        empty();
    }

    private static HBox row(Node... nodes) {
        HBox row = new HBox(10, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Button sideButton(String text, Runnable action) {
        Button button = Ui.button(Texts.tr(text), action);
        button.setPrefWidth(BUTTON_WIDTH);
        return button;
    }

    private void buildTable() {
        table.setScrolling();
        VBox.setVgrow(table, Priority.ALWAYS);
        table.addControls("", 30, commission -> Ui.label(commission == selected ? "▶" : ""));
        table.addColumn(Texts.tr("කෙ නම"), 120, "supplier_code");
        table.addColumn(Texts.tr("නම"), 220, "supplier_name");
        table.addColumn(Texts.tr("කෙ අකුර"), 90, "short_key");
        table.addColumn(Texts.tr("කොමිස් වර්ගය"), 160, commission -> {
            String type = Json.textOrEmpty(commission, "commission_type");
            return type + " - " + Texts.tr(PERCENT.equals(type) ? "විකුණුම් මත" : "බර මත");
        });
        table.addNumberColumn(Texts.tr("කොමිස්"), 120, commission -> valueOf(commission) + " " + unitOf(Json.text(commission, "commission_type")));
        table.setWhenClicked(this::select);
    }

    private static String unitOf(String type) {
        return PERCENT.equals(type) ? "%" : Texts.tr("රු./kg");
    }

    /** The saved value without zeros at its end. */
    private static String valueOf(JsonObject commission) {
        return Json.isNumeric(commission, "commission_value")
            ? new BigDecimal(Json.text(commission, "commission_value")).stripTrailingZeros().toPlainString() : "";
    }

    private String type() {
        return percent.isSelected() ? PERCENT : PER_KG;
    }

    // ------------------------------------------------------------------ list

    @Override
    public void start() {
        read();
        code.requestFocus();
    }

    private void read() {
        session.run(() -> Json.objects(session.request("GET", ADDRESS, null).getArray()), list -> {
            commissions = list;
            showMatching();
        }, problem -> showNote(problem.getMessage(), false));
    }

    /** While a new one is added, the code typed so far filters the list. */
    private void showMatching() {
        String text = code.getText().trim();
        table.show(selected != null || text.isEmpty() ? commissions
            : commissions.stream().filter(commission -> Json.code(commission, "supplier_code").startsWith(text)).collect(Collectors.toList()));
    }

    private void showNote(String text, boolean isGood) {
        note.setText(text);
        note.getStyleClass().setAll("label", isGood ? "master-note" : "error-box");
        Ui.setShown(note, !text.isEmpty());
    }

    // ------------------------------------------------------------------ form

    private void select(JsonObject commission) {
        selected = commission;
        code.setText(Json.textOrEmpty(commission, "supplier_code"));
        name.setText(Json.textOrEmpty(commission, "supplier_name"));
        shortKey.setText(Json.textOrEmpty(commission, "short_key"));
        (PERCENT.equals(Json.text(commission, "commission_type")) ? percent : perKg).setSelected(true);
        value.setText(valueOf(commission));
        showNote("", true);
        showState();
        showMatching();
        Ui.focus(value);
    }

    private void showState() {
        code.setDisable(selected != null); // the code of a saved commission cannot be changed
        add.setDisable(selected != null || saving);
        change.setDisable(selected == null || saving);
        delete.setDisable(selected == null || saving);
        table.setMarked(selected == null ? null : Json.id(selected));
    }

    private void empty() {
        selected = null;
        perKg.setSelected(true);
        for (TextField field : List.of(code, name, shortKey, value)) {
            field.clear();
        }
        showNote("", true);
        showState();
        showMatching();
        code.requestFocus();
    }

    private void clear() {
        if (!saving) {
            empty();
        }
    }

    // ------------------------------------------------------------------ changes

    private void save() {
        if (code.getText().trim().isEmpty()) {
            showNote(Texts.tr("කෙ නම ඇතුළත් කරන්න."), false);
            code.requestFocus();
            return;
        }
        if (!value.getText().matches(".*\\d.*")) {
            showNote(Texts.tr("කොමිස් අගය ඇතුළත් කරන්න."), false);
            value.requestFocus();
            return;
        }
        JsonObject body = Json.object("supplier_code", code.getText(), "supplier_name", name.getText(), "short_key", shortKey.getText(),
            "commission_type", type(), "commission_value", Json.number(value.getText()));
        if (selected == null) {
            send(() -> session.request("POST", ADDRESS, body), Texts.tr("එකතු කළා."));
        } else {
            String address = ADDRESS + "/" + Json.id(selected);
            send(() -> session.request("PUT", address, body), Texts.tr("යාවත්කාලීන කළා."));
        }
    }

    private void delete() {
        if (Ui.confirm(Ui.windowOf(this), code.getText() + ": " + Texts.tr("මෙම කොමිස් සැකසුම මකන්නද?"))) {
            String address = ADDRESS + "/" + Json.id(selected);
            send(() -> session.request("DELETE", address, null), Texts.tr("මකා දැමුවා."));
        }
    }

    private void send(Supplier<ApiResponse> request, String doneText) {
        if (saving) {
            return;
        }
        saving = true;
        showState();
        session.save(request, answer -> {
            saving = false;
            empty();
            int recalculated = Json.integer(answer.getObject(), "recalculated_sales");
            showNote(doneText + (recalculated > 0 ? " (" + recalculated + " " + Texts.tr("විකුණුම් නැවත ගණනය කළා") + ")" : ""), true);
            read();
        }, problem -> {
            saving = false;
            showState();
            showNote(problem.getMessage(), false);
        });
    }
}
