package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Loans given and paid back, expenses, salaries and other income of the day. For a loan the customer's balance is shown,
 * and the server sends the customer an SMS. Everything is kept in the hosted database only.
 */
class IncomeExpenseView extends ScrollPane implements Screen {

    private static final int DAYS_TO_PAY = 30;
    private static final double LABEL_WIDTH = 170;
    private static final double FIELD_HEIGHT = 40;
    private static final Map<String, String> OTHER_KINDS = new HashMap<>();

    static {
        OTHER_KINDS.put("outgoing", "වියදම");
        OTHER_KINDS.put("farmer_today", "ගොවි ණය");
        OTHER_KINDS.put("farmer_old", "ගොවි ණය ලැබීම");
        OTHER_KINDS.put("grn_damage", "GRN හානි");
    }

    /** What can be entered here. */
    private enum Mode {
        NEW_LOAN("අලුත් ණය එකතුව", "today", null, "ණයට ගැනීම"),
        SETTLED_LOAN("පෙර ණය ලැබීම", "old", null, "පෙර ණය ගෙවීම"),
        EXPENSE("වියදම", "outgoing", "expense", "වියදම"),
        OTHER_PAYMENT("වෙනත් ගෙවීම", "outgoing", "other_payment", "වෙනත් ගෙවීම"),
        SALARY("වැටුප්", "outgoing", "salary", "වැටුප්"),
        INCOME("ආදායම", "ingoing", "income", "ආදායම");

        private final String title;
        private final String loanType;
        private final String category;
        private final String description;

        Mode(String title, String loanType, String category, String description) {
            this.title = title;
            this.loanType = loanType;
            this.category = category;
            this.description = description;
        }

        private boolean isLoan() {
            return category == null;
        }
    }

    private final Session session;
    private List<JsonObject> customers = List.of();
    private Mode mode = Mode.NEW_LOAN;

    private final ToggleGroup modes = new ToggleGroup();
    private final CodeField customer = new CodeField(Texts.tr("ගෙණුම්කරු කේතය"), 260, "short_name", Texts.tr("කේතය"), "name", Texts.tr("නම"),
        this::find, record -> Json.textOrEmpty(record, "short_name"));
    private final Label balance = Ui.label("", "amber-text");
    private final DatePicker dueDate = Ui.datePicker(null);
    private final TextField description = Ui.field("", 520, "entry-field");
    private final TextField amount = Ui.numeric(Ui.field("0.00", 200, "entry-field", "number-field"));
    private final TextField phone = Ui.field(Texts.tr("දුරකථන අංකය"), 240, "entry-field");
    private final Label smsNote = Ui.label("", "green-text");
    private final Label note = Ui.label("", "green-text");
    private final Button save = Ui.button(Texts.tr("සුරකින්න"), this::save, "primary-button");
    private final HBox customerRow = row(Texts.tr("ණය කරු"), customer, balance);
    private final HBox dueRow = row(Texts.tr("ගෙවිය යුතු දිනය"), dueDate);
    private final HBox smsRow = row("SMS", phone, smsNote);
    private final RecordTable table = new RecordTable();
    private final Label totals = Ui.label("", "strong-text");

    /** @param showLoanReport opens the report of all loans */
    IncomeExpenseView(Session session, Runnable showLoanReport) {
        this.session = session;
        setFitToWidth(true);
        getStyleClass().addAll("bill-page", "income-page");
        HBox head = new HBox(12, Ui.label(Texts.tr("ආදායම/වියදම"), "screen-title"), Ui.spacer(), Ui.button(Texts.tr("ණය වාර්තාව"), showLoanReport, "amber-button"));
        head.setAlignment(Pos.CENTER_LEFT);
        buildTable();
        VBox form = new VBox(10, customerRow, dueRow, row(Texts.tr("විස්තරය"), description), row(Texts.tr("මුදල"), amount, save), smsRow, note);
        form.getStyleClass().add("form-box");
        VBox page = new VBox(10, head, buildModes(), form, table, totals);
        dueDate.setPrefHeight(FIELD_HEIGHT);
        page.getStyleClass().add("bill-form");
        setContent(page);
        Ui.hideWhenEmpty(note);
        connectFields();
        choose(Mode.NEW_LOAN);
    }

    private static HBox row(String title, Node... nodes) {
        Label label = Ui.label(title, "strong-text");
        label.setMinWidth(LABEL_WIDTH);
        HBox row = new HBox(12, label);
        row.getChildren().addAll(nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private FlowPane buildModes() {
        FlowPane buttons = new FlowPane(8, 8);
        for (Mode choice : Mode.values()) {
            ToggleButton button = new ToggleButton(Texts.tr(choice.title));
            button.getStyleClass().add("mode-button");
            button.setFocusTraversable(false);
            button.setToggleGroup(modes);
            button.setSelected(choice == mode);
            button.setOnAction(event -> {
                button.setSelected(true); // a second click does not switch it off
                choose(choice);
                focusFirst();
            });
            buttons.getChildren().add(button);
        }
        return buttons;
    }

    private void buildTable() {
        table.addColumn(Texts.tr("කුමක්ද"), 200, IncomeExpenseView::kindOf);
        table.addColumn(Texts.tr("විස්තරය"), 340, entry -> {
            String due = Json.textOrEmpty(entry, "due_date");
            return Json.textOrEmpty(entry, "description") + (due.length() < 10 ? "" : " (" + Texts.tr("ගෙවිය යුතු") + " " + due.substring(0, 10) + ")");
        });
        table.addNumberColumn(Texts.tr("මුදල"), 120, entry -> (Json.number(entry, "amount") < 0 ? "- " : "+ ") + Ui.money(Math.abs(Json.number(entry, "amount"))));
        table.addColumn(Texts.tr("වේලා"), 130, entry -> Ui.localTime(Json.textOrEmpty(entry, "created_at")));
        table.addControls("", 110, entry -> Ui.button(Texts.tr("මකන්න"), () -> delete(entry), "delete-button"));
    }

    private static String kindOf(JsonObject entry) {
        String who = Json.textOrEmpty(entry, "customer_short_name");
        String type = Json.textOrEmpty(entry, "loan_type");
        String category = Json.text(entry, "category");
        String title = OTHER_KINDS.getOrDefault(type, type);
        for (Mode known : Mode.values()) {
            if (known.isLoan() ? known.loanType.equals(type) : known.category.equals(category)) {
                title = known.title;
            }
        }
        if (category == null && "ingoing".equals(type)) {
            title = Mode.INCOME.title;
        }
        return Texts.tr(title) + (who.isEmpty() ? "" : " · " + who);
    }

    private void connectFields() {
        customer.setChoosesAtOnce(false);
        customer.setWhenChosen(this::customerChanged);
        customer.setWhenDone(() -> {
            customerChanged();
            (mode == Mode.NEW_LOAN ? dueDate : description).requestFocus();
        });
        Ui.onEnter(dueDate, () -> Ui.focus(description));
        description.setOnAction(event -> Ui.focus(amount));
        amount.setOnAction(event -> {
            if (smsRow.isVisible() && phone.isVisible() && phone.getText().isEmpty()) {
                phone.requestFocus();
            } else {
                save();
            }
        });
        phone.setOnAction(event -> save());
        phone.textProperty().addListener((property, before, text) -> showSmsNote());
    }

    // ------------------------------------------------------------------ data

    /** Codes that start with the text first, then codes and names that contain it. */
    private List<JsonObject> find(String text) {
        List<JsonObject> found = customers.stream().filter(record -> Json.code(record, "short_name").startsWith(text)).collect(Collectors.toList());
        customers.stream().filter(record -> !found.contains(record))
            .filter(record -> Json.code(record, "short_name").contains(text) || Json.code(record, "name").contains(text)).forEach(found::add);
        return found;
    }

    @Override
    public void start() {
        readCustomers();
        readEntries();
        applyCss(); // builds the page, so its fields can take the cursor
        focusFirst();
    }

    private void readCustomers() {
        session.run(() -> Json.objects(session.request("GET", "/customers", null).getArray()), list -> {
            customers = list;
            showSmsNote();
        }, this::failed);
    }

    private void readEntries() {
        session.run(() -> Json.objects(session.request("GET", "/customers-loans/data", null).getObject(), "loans"), entries -> {
            table.show(entries);
            double income = entries.stream().mapToDouble(entry -> Math.max(0, Json.number(entry, "amount"))).sum();
            double expense = entries.stream().mapToDouble(entry -> Math.max(0, -Json.number(entry, "amount"))).sum();
            totals.setText(Texts.tr("ලැබීම්") + ": Rs. " + Ui.money(income) + "        " + Texts.tr("ගෙවීම්") + ": Rs. " + Ui.money(expense));
        }, this::failed);
    }

    private void failed(RuntimeException problem) {
        showNote(problem.getMessage(), false);
    }

    private void showNote(String text, boolean isGood) {
        note.setText(text);
        note.getStyleClass().setAll("label", isGood ? "green-text" : "red-text");
    }

    // ------------------------------------------------------------------ form

    private void focusFirst() {
        (mode.isLoan() ? customer : description).requestFocus();
    }

    private void choose(Mode next) {
        boolean keepsCustomer = mode.isLoan() && next.isLoan();
        mode = next;
        showNote("", true);
        Ui.setShown(customerRow, mode.isLoan());
        Ui.setShown(dueRow, mode == Mode.NEW_LOAN);
        clear(keepsCustomer);
    }

    private void clear(boolean keepsCustomer) {
        description.setText(mode.isLoan() ? Texts.tr(mode.description) : "");
        description.setPromptText(mode.isLoan() ? "" : Texts.tr("විස්තරය ඇතුළත් කරන්න") + " (" + Texts.tr(mode.title) + ")");
        amount.clear();
        phone.clear();
        dueDate.setValue(LocalDate.now().plusDays(DAYS_TO_PAY));
        if (!keepsCustomer) {
            customer.setChosen(null);
        }
        customerChanged();
    }

    private String customerCode() {
        return Json.code(customer.getChosen() == null ? customer.getTyped() : customer.getText());
    }

    /** The customer in the database, or null for a new code. */
    private JsonObject knownCustomer() {
        String code = customerCode();
        return code.isEmpty() ? null : customers.stream().filter(record -> Json.code(record, "short_name").equals(code)).findFirst().orElse(null);
    }

    private void customerChanged() {
        showSmsNote();
        balance.setText("");
        String code = customerCode();
        if (!mode.isLoan() || code.isEmpty()) {
            return;
        }
        JsonObject known = knownCustomer();
        String newNote = known == null ? "   + " + Texts.tr("නව ගෙණුම්කරු") : "";
        String address = known != null ? "/customers/" + Json.id(known) + "/loans-total"
            : "/customers-loans-total-by-name?name=" + URLEncoder.encode(code, StandardCharsets.UTF_8);
        session.run(() -> session.request("GET", address, null).getObject(), answer -> {
            if (code.equals(customerCode())) { // the server counts what the customer owes as a minus
                balance.setText(Texts.tr("ණය ශේෂය") + ": Rs. " + Ui.money(0 - Json.number(answer, "total_amount")) + newNote);
            }
        }, problem -> balance.setText(newNote));
    }

    private void showSmsNote() {
        String saved = PhoneNumber.mobile(Json.text(knownCustomer(), "telephone_no"));
        String typed = PhoneNumber.mobile(phone.getText());
        Ui.setShown(smsRow, mode.isLoan() && !customerCode().isEmpty());
        Ui.setShown(phone, saved.isEmpty());
        smsNote.setText(!saved.isEmpty() ? Texts.tr("SMS යැවේ") + " → " + saved
            : !typed.isEmpty() ? Texts.tr("අංකය සුරැකී SMS යැවේ") + " → " + typed : Texts.tr("දුරකථන අංකයක් නැත · SMS නොයැවේ"));
    }

    // ------------------------------------------------------------------ changes

    private JsonObject form() {
        String text = description.getText().trim();
        JsonObject body = Json.object("loan_type", mode.loanType, "settling_way", "cash", "amount", Json.number(amount.getText()),
            "description", text.isEmpty() ? Texts.tr(mode.description) : text);
        if (!mode.isLoan()) {
            body.addProperty("category", mode.category);
            return body;
        }
        JsonObject known = knownCustomer();
        if (known != null) {
            body.addProperty("customer_id", Json.id(known));
        } else {
            body.addProperty("customer_short_name", customerCode());
            body.addProperty("create_customer", true);
        }
        body.addProperty("send_sms", true);
        String number = PhoneNumber.mobile(phone.getText());
        if (phone.isVisible() && !number.isEmpty()) {
            body.addProperty("telephone_no", number);
        }
        String due = Ui.dateOf(dueDate);
        if (mode == Mode.NEW_LOAN && !due.isEmpty()) {
            body.addProperty("due_date", due);
        }
        return body;
    }

    private void save() {
        if (save.isDisabled()) {
            return;
        }
        if (mode.isLoan() && customerCode().isEmpty()) {
            showNote(Texts.tr("ණය කරු තෝරන්න"), false);
            customer.requestFocus();
            return;
        }
        if (Json.number(amount.getText()) <= 0) {
            showNote(Texts.tr("මුදල ඇතුළත් කරන්න"), false);
            amount.requestFocus();
            return;
        }
        JsonObject body = form();
        String done = Texts.tr(mode.title) + ": Rs. " + Ui.money(Json.number(body, "amount")) + " " + Texts.tr("සුරැකිණි");
        save.setDisable(true);
        session.save(() -> session.request("POST", "/customers-loans", body).getObject(), answer -> {
            save.setDisable(false);
            clear(mode.isLoan());
            JsonObject sms = Json.child(answer, "sms");
            boolean isSent = List.of("queued", "sent").contains(Json.textOrEmpty(sms, "status"));
            showNote("✓ " + done + (sms == null ? "" : " · " + (isSent ? Texts.tr("SMS යැවේ") : Json.textOrEmpty(sms, "message"))), true);
            readCustomers();
            readEntries();
            focusFirst();
        }, problem -> {
            save.setDisable(false);
            failed(problem);
        });
    }

    private void delete(JsonObject entry) {
        if (Ui.confirm(Ui.windowOf(this), Texts.tr("මෙම වාර්තාව මකන්නද?") + "\n" + kindOf(entry) + " · Rs. " + Ui.money(Math.abs(Json.number(entry, "amount"))))) {
            session.save(() -> session.request("DELETE", "/customers-loans/" + Json.id(entry), null), answer -> {
                readEntries();
                customerChanged();
            }, this::failed);
        }
    }
}
