package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;

/** SMS about loans (text.lk): the settings, this month's balance SMS, and what was sent. */
class SmsSettingsView extends VBox implements Screen {

    private static final double FIELD_WIDTH = 360;
    private static final int DAYS = 28;

    private final Session session;
    private final Label state = Ui.label("", "master-title");
    private final Label balance = Ui.label("");
    private final Label note = new Label();

    private final PasswordField token = new PasswordField();
    private final TextField sender = Ui.field(Texts.tr("text.lk හි අනුමත නම"), FIELD_WIDTH);
    private final TextField shopName = Ui.field(Texts.tr("උදා:") + " " + Shop.name(), FIELD_WIDTH);
    private final ComboBox<Integer> monthlyDay = new ComboBox<>();
    private final TextField testPhone = Ui.field("0771234567", FIELD_WIDTH);
    private final CheckBox enabled = new CheckBox(Texts.tr("SMS ක්‍රියාත්මකයි"));
    private final CheckBox entrySms = new CheckBox(Texts.tr("ණය දීමේදී / පියවීමේදී SMS"));
    private final CheckBox monthlySms = new CheckBox(Texts.tr("මාසික ණය ශේෂ SMS"));
    private final Button save = Ui.button(Texts.tr("පරීක්ෂා කර සුරකින්න"), this::save, "primary-button");

    private final Label month = Ui.label("");
    private final Button sendNow = Ui.button(Texts.tr("නොලැබූ අයට දැන් යවන්න"), this::sendMonthly, "primary-button");
    private final RecordTable recipients = new RecordTable();
    private final RecordTable log = new RecordTable();

    SmsSettingsView(Session session) {
        this.session = session;
        for (int day = 1; day <= DAYS; day++) {
            monthlyDay.getItems().add(day);
        }
        buildTables();
        note.setWrapText(true);
        TabPane tabs = new TabPane(tab("සැකසුම්", buildForm()), tab("මාසික SMS", buildMonthly()), tab("SMS ලොග්", log));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        HBox head = new HBox(16, state, balance, Ui.button("⟳", this::readAll));
        head.setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("master-page");
        getChildren().addAll(Ui.label(Texts.tr("ණය SMS (text.lk)"), "master-title"), head, note, tabs);
    }

    private static Tab tab(String title, Node content) {
        VBox page = new VBox(content);
        page.setStyle("-fx-padding: 14;");
        VBox.setVgrow(content, Priority.ALWAYS);
        return new Tab(Texts.tr(title), page);
    }

    private Node buildForm() {
        token.setMaxWidth(FIELD_WIDTH);
        GridPane form = new GridPane();
        form.setHgap(14);
        form.setVgap(10);
        form.addRow(0, Ui.label("API Token *", "form-label"), token);
        form.addRow(1, Ui.label("Sender ID *", "form-label"), sender);
        form.addRow(2, Ui.label(Texts.tr("SMS අවසානයේ ආයතනයේ නම"), "form-label"), shopName);
        form.addRow(3, Ui.label(Texts.tr("මාසික SMS දිනය"), "form-label"), monthlyDay);
        form.addRow(4, Ui.label(Texts.tr("පරීක්ෂණ SMS අංකය (අවශ්‍ය නම්)"), "form-label"), testPhone);
        Label info = FormPage.wrapped(Texts.tr("සුරකින විට විස්තර text.lk සමඟ පරීක්ෂා කෙරේ; වැරදි නම් සුරැකෙන්නේ නැත. "
            + "පරීක්ෂණ අංකයක් දුන්නොත් එයට පරීක්ෂණ SMS එකක් යවයි."), "form-label");
        return new VBox(12, form, new FlowPane(20, 8, enabled, entrySms, monthlySms), info, save);
    }

    private Node buildMonthly() {
        HBox tools = new HBox(14, month, sendNow);
        tools.setAlignment(Pos.CENTER_LEFT);
        VBox.setVgrow(recipients, Priority.ALWAYS);
        return new VBox(12, tools, recipients);
    }

    private void buildTables() {
        recipients.setScrolling();
        recipients.addColumn(Texts.tr("ගනුදෙනුකරු"), 220, "name");
        recipients.addColumn(Texts.tr("දුරකථන"), 140, "phone");
        recipients.addNumberColumn(Texts.tr("ණය ශේෂය (රු.)"), 140, person -> Ui.money(Json.number(person, "balance")));
        recipients.addColumn(Texts.tr("මෙම මාසය"), 140, person -> Texts.tr(Json.isTrue(person, "sent") ? "✔ යවා ඇත" : "තවම නැත"));
        log.setScrolling();
        log.addColumn(Texts.tr("වේලාව"), 140, sms -> Json.textOrEmpty(sms, "created_at"));
        log.addColumn(Texts.tr("වර්ගය"), 150, SmsSettingsView::kindOf);
        log.addColumn(Texts.tr("ගනුදෙනුකරු / ගොවියා"), 160, sms -> Json.textOrEmpty(sms, Json.textOrEmpty(sms, "party_name").isEmpty() ? "party_key" : "party_name"));
        log.addColumn(Texts.tr("දුරකථන"), 120, "phone");
        log.addNumberColumn(Texts.tr("ශේෂය"), 110, sms -> Json.isNumeric(sms, "balance") ? Ui.money(Json.number(sms, "balance")) : "");
        log.addColumn(Texts.tr("තත්ත්වය"), 110, sms -> Texts.tr("sent".equals(Json.text(sms, "status")) ? "✔ යැව්වා" : "✖ අසාර්ථක"));
        log.setWhenClicked(sms -> Ui.message(Ui.windowOf(this), Json.textOrEmpty(sms, "message")));
    }

    private static String kindOf(JsonObject sms) {
        if ("monthly".equals(Json.text(sms, "kind"))) {
            return Texts.tr("මාසික") + " " + Json.textOrEmpty(sms, "period");
        }
        return Texts.tr("farmer".equals(Json.text(sms, "party_type")) ? "ගොවි ණය / පියවීම" : "ණය / පියවීම");
    }

    // ------------------------------------------------------------------ data

    @Override
    public void start() {
        readAll();
    }

    private void readAll() {
        session.run(() -> session.request("GET", "/loan-sms/settings", null).getObject(), this::showSettings, this::failed);
        readStatus();
    }

    private void readStatus() {
        session.run(() -> session.request("GET", "/loan-sms/status", null).getObject(), this::showStatus, this::failed);
    }

    private void readBalance() {
        session.run(() -> session.request("GET", "/loan-sms/balance", null).getObject(), answer -> balance.setText(Texts.tr("text.lk ශේෂය:") + " "
            + Json.textOrEmpty(answer, Json.isTrue(answer, "ok") ? "balance" : "message")), this::failed);
    }

    private void failed(RuntimeException problem) {
        showNote(problem.getMessage(), false);
    }

    private void showNote(String text, boolean isGood) {
        note.setText(text);
        note.getStyleClass().setAll("label", isGood ? "master-note" : "master-error");
    }

    private void showSettings(JsonObject settings) {
        boolean isWorking = Json.isTrue(settings, "working");
        boolean isStopped = Json.isTrue(settings, "configured") && !Json.isTrue(settings, "enabled");
        state.setText(Texts.tr(isWorking ? "✅ SMS ක්‍රියාත්මකයි" : isStopped ? "SMS නවතා ඇත" : "SMS සකසා නැත").replace("✅ ", ""));
        String masked = Json.textOrEmpty(settings, "api_key_masked");
        token.clear();
        token.setPromptText(masked.isEmpty() ? "text.lk → Developers → API Token" : masked);
        sender.setText(Json.textOrEmpty(settings, "sender_id"));
        shopName.setText(Json.textOrEmpty(settings, "shop_name"));
        monthlyDay.setValue(Math.max(1, Json.integer(settings, "monthly_day")));
        enabled.setSelected(Json.isTrue(settings, "enabled"));
        entrySms.setSelected(Json.isTrue(settings, "entry_sms"));
        monthlySms.setSelected(Json.isTrue(settings, "monthly_sms"));
        balance.setText("");
        if (isWorking) {
            readBalance();
        }
    }

    private void showStatus(JsonObject status) {
        month.setText(Texts.tr("මාසය") + " " + Json.textOrEmpty(status, "period") + "   "
            + Texts.tr(Json.isTrue(status, "monthly_ran") ? "මෙම මාසයේ යවා ඇත" : "මෙම මාසයේ තවම නැත"));
        sendNow.setDisable(!Json.isTrue(status, "monthly_on"));
        recipients.show(Json.objects(status, "recipients"));
        log.show(Json.objects(status, "logs"));
    }

    // ------------------------------------------------------------------ changes

    private void save() {
        JsonObject body = Json.object("api_key", token.getText().trim(), "sender_id", sender.getText().trim(), "shop_name", shopName.getText().trim(),
            "monthly_day", monthlyDay.getValue(), "enabled", enabled.isSelected(), "entry_sms", entrySms.isSelected(), "monthly_sms", monthlySms.isSelected(),
            "test_phone", testPhone.getText().trim().isEmpty() ? null : testPhone.getText().trim());
        save.setDisable(true);
        showNote(Texts.tr("text.lk සමඟ පරීක්ෂා කරමින්…"), true);
        session.run(() -> session.request("POST", "/loan-sms/settings", body).getObject(), answer -> {
            save.setDisable(false);
            showSettings(Json.child(answer, "settings"));
            showNote(Json.textOrEmpty(answer, "message"), true);
            readStatus();
        }, problem -> {
            save.setDisable(false);
            failed(problem);
        });
    }

    private void sendMonthly() {
        List<JsonObject> people = recipients.getItems();
        long waiting = people.stream().filter(person -> !Json.isTrue(person, "sent")).count();
        if (!Ui.confirm(Ui.windowOf(this), Texts.tr("මෙම මාසයේ ණය ශේෂ SMS තවම නොලැබූ සියලුම ගනුදෙනුකරුවන්ට දැන් යවන්නද?") + " (" + waiting + ")")) {
            return;
        }
        sendNow.setDisable(true);
        session.run(() -> session.request("POST", "/loan-sms/monthly", null).getObject(), answer -> {
            showNote(Json.isTrue(answer, "busy") ? Texts.tr("මාසික SMS දැනටමත් යැවෙමින් පවතී. මඳ වේලාවකින් නැවත බලන්න.")
                : Texts.tr("යැව්වා") + " " + Json.integer(answer, "sent") + " · " + Texts.tr("අසාර්ථක") + " " + Json.integer(answer, "failed") + " · "
                    + Texts.tr("කලින් යවා ඇති") + " " + Json.integer(answer, "skipped"), Json.integer(answer, "failed") == 0);
            readAll();
        }, problem -> {
            sendNow.setDisable(false);
            failed(problem);
        });
    }
}
