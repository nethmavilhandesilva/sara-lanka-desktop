package lk.saralanka.desktop.ui;

import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.Popup;
import javafx.stage.Window;
import javafx.util.Duration;
import javafx.util.StringConverter;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Small building blocks that several screens use. */
public final class Ui {

    /** Fonts with Sinhala letters: Windows, Mac, others. */
    private static final List<String> SINHALA_FONTS = List.of("Iskoola Pota", "Nirmala UI", "Sinhala Sangam MN", "Sinhala MN", "Noto Sans Sinhala");
    private static final double NOTE_WIDTH = 420;
    private static final double NOTE_MARGIN = 60;
    private static final Duration NOTE_TIME = Duration.seconds(6);
    private static final DateTimeFormatter LOCAL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("Asia/Colombo"));
    private static final String DIGITS = "\\d*\\.?\\d*";

    /** Loaded once, and only when it is needed. Java does not add it to the list of the installed fonts. */
    private static final class BoldFont {
        private static final String FAMILY = Font.loadFont(Shop.class.getResourceAsStream("NotoSansSinhala-Bold.ttf"), 14).getFamily();
    }

    private Ui() {
    }

    /** The font for bills and other printed papers. */
    public static String fontFamily() {
        List<String> installed = Font.getFamilies();
        return SINHALA_FONTS.stream().filter(installed::contains).findFirst().orElse("System");
    }

    /** The font for the screens. The Sinhala font of the Mac has no bold letters, so there the program brings its own one. */
    public static String screenFont() {
        String family = fontFamily();
        return family.startsWith("Sinhala") ? BoldFont.FAMILY : family;
    }

    /** For example 1,234.50 */
    public static String money(double value) {
        return format("#,##0.00", value);
    }

    /** For example 1,234.5: at most two decimals, and none that are zero. */
    public static String shortNumber(double value) {
        return format("#,##0.##", value);
    }

    /** For example 11.25 or 1,000.125: weights have up to three decimals. */
    public static String weight(double value) {
        return format("#,##0.###", value);
    }

    /** For example 1234.5: for entry fields. */
    public static String plainNumber(double value) {
        return format("0.##", value);
    }

    private static String format(String pattern, double value) {
        DecimalFormat format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.US));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(BigDecimal.valueOf(value));
    }

    public static Label label(String text, String... styleClasses) {
        Label label = new Label(text);
        label.getStyleClass().addAll(styleClasses);
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    public static Button button(String text, Runnable action, String... styleClasses) {
        Button button = new Button(text);
        button.getStyleClass().addAll(styleClasses);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> action.run());
        return button;
    }

    /** A white card with a dark blue title, as the pages of the website. The last node takes the free height when it can grow. */
    public static VBox panel(String title, Node... content) {
        Label band = label(title, "title-band");
        band.setMaxWidth(Double.MAX_VALUE);
        VBox body = new VBox(12, content);
        body.getStyleClass().add("panel-body");
        VBox.setVgrow(body, Priority.ALWAYS);
        VBox panel = new VBox(band, body);
        panel.getStyleClass().add("panel");
        VBox.setVgrow(panel, Priority.ALWAYS);
        return panel;
    }

    /** A text that is cut with "..." when there is no room for it. */
    public static Label shrinkingLabel(String... styleClasses) {
        Label label = label("", styleClasses);
        label.setMinWidth(0);
        return label;
    }

    /** A field with its name above it. */
    public static VBox named(String name, Node field) {
        return named(label(name, "field-label"), field);
    }

    public static VBox named(Label name, Node field) {
        return new VBox(2, name, field);
    }

    /** On a narrow screen the field may become as small as this. */
    public static <T extends Region> T shrinking(T field, double smallest) {
        field.setMinWidth(smallest);
        return field;
    }

    /** Takes all free space between its neighbours. */
    public static Region spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    public static TextField field(String placeholder, double width, String... styleClasses) {
        TextField field = new TextField();
        field.setPromptText(placeholder);
        field.setMinWidth(width);
        field.setPrefWidth(width);
        field.setMaxWidth(width);
        field.getStyleClass().addAll(styleClasses);
        return field;
    }

    /** Everything typed becomes upper case. */
    public static TextField upperCase(TextField field) {
        field.setTextFormatter(new TextFormatter<>(change -> {
            change.setText(change.getText().toUpperCase(Locale.ROOT));
            return change;
        }));
        return field;
    }

    /** Only digits and one decimal point can be typed. */
    public static TextField numeric(TextField field) {
        field.setTextFormatter(new TextFormatter<>(change -> change.getControlNewText().matches(DIGITS) ? change : null));
        return field;
    }

    /** A time of the server (UTC, for example "2026-12-31T04:10:00.000000Z") as date and time of Sri Lanka. */
    public static String localTime(String time) {
        try {
            return LOCAL_TIME.format(OffsetDateTime.parse(time));
        } catch (DateTimeParseException e) {
            return time.replace('T', ' '); // saved without a time zone: already local
        }
    }

    /** A date field that shows and accepts dates like 2026-12-31. */
    public static DatePicker datePicker(LocalDate date) {
        DatePicker picker = new DatePicker(date);
        picker.setPromptText("yyyy-mm-dd");
        picker.setConverter(new StringConverter<>() {
            @Override
            public String toString(LocalDate value) {
                return value == null ? "" : value.toString();
            }

            @Override
            public LocalDate fromString(String text) {
                try {
                    return LocalDate.parse(text.trim());
                } catch (DateTimeParseException e) {
                    return null;
                }
            }
        });
        return picker;
    }

    /** Runs the action when Enter is pressed in the date field. */
    public static void onEnter(DatePicker picker, Runnable action) {
        picker.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                event.consume();
                action.run();
            }
        });
    }

    /** The date in the field, also when it was just typed; an empty text when there is no valid date. */
    public static String dateOf(DatePicker picker) {
        return Objects.toString(picker.getConverter().fromString(picker.getEditor().getText()), "");
    }

    public static void focus(TextField field) {
        field.requestFocus();
        field.selectAll();
    }

    /** Shows or hides a node; a hidden one takes no space. */
    public static void setShown(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /** The window of the screen; the main window when another screen was opened in the meantime. */
    public static Window windowOf(Node screen) {
        return screen.getScene() == null ? Window.getWindows().get(0) : screen.getScene().getWindow();
    }

    /** An empty label takes no space. */
    public static void hideWhenEmpty(Label label) {
        label.managedProperty().bind(label.textProperty().isNotEmpty());
    }

    public static void message(Window owner, String text) {
        alert(owner, Alert.AlertType.INFORMATION, text, okButton()).showAndWait();
    }

    /** A small note at the bottom of the window that goes away by itself. Nobody has to answer it. */
    public static void note(Window owner, String text) {
        Label label = FormPage.wrapped(text, "");
        label.setMaxWidth(NOTE_WIDTH);
        label.setStyle("-fx-background-color: #ffc107; -fx-text-fill: black; -fx-background-radius: 8; -fx-padding: 12 16; -fx-font-size: 14px;"
            + " -fx-font-weight: bold; -fx-font-family: '" + screenFont() + "';");
        Popup popup = new Popup();
        popup.getContent().add(label);
        popup.setOnShown(event -> {
            popup.setX(owner.getX() + owner.getWidth() - popup.getWidth() - NOTE_MARGIN);
            popup.setY(owner.getY() + owner.getHeight() - popup.getHeight() - NOTE_MARGIN);
        });
        popup.show(owner);
        PauseTransition time = new PauseTransition(NOTE_TIME);
        time.setOnFinished(event -> popup.hide());
        time.play();
    }

    /** A message for the time something takes; the caller shows and closes it. */
    public static Alert waiting(Window owner, String text) {
        return alert(owner, Alert.AlertType.INFORMATION, text, cancelButton());
    }

    public static boolean confirm(Window owner, String text) {
        ButtonType ok = okButton();
        return alert(owner, Alert.AlertType.CONFIRMATION, text, ok, cancelButton()).showAndWait().filter(ok::equals).isPresent();
    }

    /** "OK" in the language of the screens. Enter presses it. */
    public static ButtonType okButton() {
        return new ButtonType(Texts.tr("හරි"), ButtonBar.ButtonData.OK_DONE);
    }

    /** "Cancel" in the language of the screens. Esc presses it. */
    public static ButtonType cancelButton() {
        return new ButtonType(Texts.tr("අවලංගු කරන්න"), ButtonBar.ButtonData.CANCEL_CLOSE);
    }

    private static Alert alert(Window owner, Alert.AlertType type, String text, ButtonType... buttons) {
        Alert alert = new Alert(type, text, buttons);
        alert.initOwner(owner);
        alert.setHeaderText(null);
        alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        alert.getDialogPane().setStyle("-fx-font-family: '" + screenFont() + "';");
        return alert;
    }
}
