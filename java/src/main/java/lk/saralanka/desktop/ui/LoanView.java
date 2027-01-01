package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Loans given and settled, other income and expenses. Everything is read from and saved in the hosted database;
 * nothing of it is kept on this computer.
 */
class LoanView extends ScrollPane implements Screen {

    private static final Logger LOG = Logger.getLogger(LoanView.class.getName());

    private static final String CUSTOMER_OLD = "old";
    private static final String CUSTOMER_TODAY = "today";
    private static final String FARMER_OLD = "farmer_old";
    private static final String FARMER_TODAY = "farmer_today";
    private static final String INCOME = "ingoing";
    private static final String EXPENSE = "outgoing";
    private static final String RETURNS = "returns";
    /** The kinds with the words of the screen; the words are also the usual description. */
    private static final Map<String, String> KINDS = new LinkedHashMap<>();
    private static final double FIELD_WIDTH = 190;
    private static final double FIELD_HEIGHT = 40;

    static {
        KINDS.put(CUSTOMER_OLD, "වෙළෙන්දාගේ ලාද පරණ නය");
        KINDS.put(CUSTOMER_TODAY, "වෙළෙන්දාගේ අද දින නය ගැනීම");
        KINDS.put(FARMER_OLD, "ගොවියා ලාද පරණ නය");
        KINDS.put(FARMER_TODAY, "ගොවියා අද දින නය ගැනීම");
        KINDS.put(INCOME, "වෙනත් ලාභීම/ආදායම්");
        KINDS.put(EXPENSE, "වි‍යදම්");
        KINDS.put(RETURNS, "ආපසු පැමිණි");
    }

    private final Session session;
    private List<JsonObject> customers = List.of();
    private List<JsonObject> suppliers = List.of();
    /** The loan that is being changed, or null for a new one. */
    private JsonObject editing;

    private final ToggleGroup kind = new ToggleGroup();
    private final ToggleGroup way = new ToggleGroup();
    private final RadioButton cash = new RadioButton(Texts.tr("මුදල් (Cash)"));
    private final RadioButton cheque = new RadioButton(Texts.tr("චෙක්පත් (Cheque)"));
    private final CodeField customer = new CodeField(Texts.tr("ගෙණුම්කරු කේතය"), FIELD_WIDTH, "short_name", Texts.tr("කේතය"), "name", Texts.tr("නම"),
        text -> find(customers, "short_name", text), record -> Json.textOrEmpty(record, "short_name"));
    private final CodeField farmer = new CodeField(Texts.tr("කේතය"), FIELD_WIDTH, "code", Texts.tr("කේතය"), "name", Texts.tr("නම"),
        text -> find(suppliers, "code", text), record -> Json.textOrEmpty(record, "code"));
    private final TextField billNo = Ui.field("", FIELD_WIDTH, "entry-field");
    private final TextField amount = Ui.numeric(Ui.field("", FIELD_WIDTH, "entry-field", "number-field"));
    private final ComboBox<String> description = new ComboBox<>();
    private final DatePicker chequeDate = Ui.datePicker(LocalDate.now());
    private final TextField chequeNo = Ui.field("", FIELD_WIDTH, "entry-field");
    private final TextField bank = Ui.field("", FIELD_WIDTH, "entry-field");
    private final TextField phone = Ui.field(Texts.tr("දුරකථන අංකය"), 240, "entry-field");
    private final Label limitNote = Ui.label("", "red-text");
    private final Label totalNote = Ui.label("", "strong-text");
    private final Label smsNote = Ui.label("", "amber-text");
    private final Label answerNote = Ui.label("", "green-text");
    private final Button save = Ui.button("", this::save, "primary-button");
    private final Button cancel = Ui.button(Texts.tr("අවලංගු කරන්න"), () -> clear(description.getEditor().getText()));
    private final RecordTable table = new RecordTable();

    private final HBox wayRow = row(Ui.label(Texts.tr("ගෙවීමේ ක්‍රමය:"), "strong-text"), cash, cheque);
    private final VBox customerBox = field(Texts.tr("ගෙණුම්කරු"), customer);
    private final VBox farmerBox = field(Texts.tr("ගොවියා"), farmer);
    private final VBox billBox = field(Texts.tr("බිල් අං"), billNo);
    private final HBox amountRow = row(field(Texts.tr("මුදල"), amount), field(Texts.tr("විස්තරය"), description));
    private final HBox chequeRow = row(field(Texts.tr("දිනය"), chequeDate), field(Texts.tr("අංකය"), chequeNo), field(Texts.tr("බැංකුව"), bank));
    private final HBox smsRow = row(phone, smsNote);

    /** @param showReport opens the report of one customer's loans */
    LoanView(Session session, Runnable showReport) {
        this.session = session;
        setFitToWidth(true);
        getStyleClass().addAll("bill-page", "loan-page");
        FlowPane kinds = new FlowPane(18, 8);
        KINDS.forEach((value, text) -> {
            RadioButton button = new RadioButton(Texts.tr(text));
            button.setUserData(value);
            button.setToggleGroup(kind);
            kinds.getChildren().add(button);
        });
        cash.setToggleGroup(way);
        cheque.setToggleGroup(way);
        cash.setSelected(true);
        kind.selectToggle(kind.getToggles().get(0));
        description.setEditable(true);
        description.setPrefWidth(360);
        description.setPrefHeight(FIELD_HEIGHT);
        chequeDate.setPrefHeight(FIELD_HEIGHT);
        buildTable();
        VBox form = new VBox(10, kinds, wayRow, row(customerBox, farmerBox, billBox, totalNote), amountRow, limitNote, chequeRow, smsRow,
            row(save, cancel, Ui.button(Texts.tr("ණය වාර්තාව"), showReport), answerNote));
        form.getStyleClass().add("form-box");
        VBox page = new VBox(10, Ui.label(Texts.tr("ණය කළමනාකරණ පුවරුව"), "screen-title"), form, Ui.label(Texts.tr("අදේණු ණය වාර්තා"), "screen-title"), table);
        page.getStyleClass().add("bill-form");
        setContent(page);
        connectFields();
        Ui.hideWhenEmpty(limitNote);
        showFields();
        suggestDescription();
        showSmsNote();
    }

    private static HBox row(Node... nodes) {
        HBox row = new HBox(12, nodes);
        row.setAlignment(Pos.BOTTOM_LEFT);
        return row;
    }

    private static VBox field(String title, Node field) {
        return Ui.named(title, field);
    }

    private void buildTable() {
        table.addColumn(Texts.tr("විස්තරය"), 260, "description");
        table.addNumberColumn(Texts.tr("මුදල"), 110, loan -> Json.textOrEmpty(loan, "display_amount"));
        table.addColumn(Texts.tr("විලා"), 90, "customer_short_name");
        table.addColumn(Texts.tr("වර්ගය"), 300, LoanView::kindOf);
        table.addColumn(Texts.tr("බිල්පත් අං"), 80, loan -> Json.textOrEmpty(loan, "bill_no"));
        table.addControls(Texts.tr("ක්‍රියා"), 190, loan -> {
            HBox buttons = new HBox(6, Ui.button(Texts.tr("සංස්කරණය"), () -> edit(loan), "edit-button"), Ui.button(Texts.tr("මකන්න"), () -> delete(loan), "delete-button"));
            buttons.setAlignment(Pos.CENTER);
            return buttons;
        });
    }

    /** The kind in the words of the buttons above. */
    private static String kindOf(JsonObject loan) {
        String type = Json.textOrEmpty(loan, "loan_type");
        return Texts.tr(KINDS.getOrDefault(type, type));
    }

    /** One letter finds codes that start with it, more letters codes that contain them. */
    private static List<JsonObject> find(List<JsonObject> records, String field, String text) {
        return records.stream().filter(record -> text.length() == 1 ? Json.code(record, field).startsWith(text) : Json.code(record, field).contains(text))
            .collect(Collectors.toList());
    }

    // ------------------------------------------------------------------ data

    @Override
    public void start() {
        readPeople();
        readLoans();
    }

    private void readPeople() {
        session.run(() -> Json.objects(session.request("GET", "/customers", null).getArray()), list -> customers = list, this::notRead);
        session.run(() -> Json.objects(session.request("GET", "/suppliers", null).getArray()), list -> suppliers = list, this::notRead);
    }

    private void readLoans() {
        session.run(() -> Json.objects(session.request("GET", "/customers-loans/data", null).getObject(), "loans"), table::show, this::notRead);
    }

    private void notRead(RuntimeException problem) {
        LOG.log(Level.WARNING, "Loan data not read", problem);
        answerNote.setText(problem.getMessage());
    }

    // ------------------------------------------------------------------ fields

    private void connectFields() {
        kind.selectedToggleProperty().addListener((property, before, chosen) -> {
            customer.setChosen(null);
            farmer.setChosen(null);
            if (!isSettling()) {
                cash.setSelected(true);
            }
            showFields();
            suggestDescription();
            personChosen();
        });
        way.selectedToggleProperty().addListener((property, before, chosen) -> {
            showFields();
            suggestDescription();
        });
        bank.textProperty().addListener((property, before, text) -> suggestDescription());
        amount.textProperty().addListener((property, before, text) -> checkLimit());
        phone.textProperty().addListener((property, before, text) -> showSmsNote());
        customer.setChoosesAtOnce(false);
        farmer.setChoosesAtOnce(false);
        customer.setWhenChosen(this::personChosen);
        farmer.setWhenChosen(this::personChosen);
        // Enter goes to the next field
        customer.setWhenDone(this::afterPerson);
        farmer.setWhenDone(this::afterPerson);
        billNo.setOnAction(event -> Ui.focus(amount));
        amount.setOnAction(event -> description.requestFocus());
        description.getEditor().setOnAction(event -> (cheque.isSelected() ? chequeDate : save).requestFocus());
        Ui.onEnter(chequeDate, () -> Ui.focus(chequeNo));
        chequeNo.setOnAction(event -> Ui.focus(bank));
        bank.setOnAction(event -> save.requestFocus());
        phone.setOnAction(event -> save.requestFocus());
    }

    private void afterPerson() {
        personChosen();
        Ui.focus(billBox.isVisible() ? billNo : amount);
    }

    private String kind() {
        return (String) kind.getSelectedToggle().getUserData();
    }

    private boolean isCustomerLoan() {
        return CUSTOMER_OLD.equals(kind()) || CUSTOMER_TODAY.equals(kind());
    }

    private boolean isFarmerLoan() {
        return FARMER_OLD.equals(kind()) || FARMER_TODAY.equals(kind());
    }

    /** An old loan is paid back, in cash or with a cheque. */
    private boolean isSettling() {
        return CUSTOMER_OLD.equals(kind()) || FARMER_OLD.equals(kind());
    }

    private void showFields() {
        boolean isLoan = isCustomerLoan() || isFarmerLoan();
        boolean isReturn = RETURNS.equals(kind());
        Ui.setShown(wayRow, isSettling());
        Ui.setShown(customerBox, isCustomerLoan());
        Ui.setShown(farmerBox, isFarmerLoan());
        Ui.setShown(billBox, isLoan && !cheque.isSelected());
        Ui.setShown(amountRow, !isReturn);
        Ui.setShown(chequeRow, isSettling() && cheque.isSelected());
        Ui.setShown(save, !isReturn);
        Ui.setShown(cancel, editing != null);
        save.setText(Texts.tr(editing == null ? "එක් කරන්න" : "යාවත්කාලීන කරන්න"));
        if (EXPENSE.equals(kind())) {
            description.getItems().setAll("Petrol", "Diesel", Texts.tr("වෙනත් වියදම්"));
        } else {
            description.getItems().clear();
        }
    }

    private void suggestDescription() {
        if (editing != null || EXPENSE.equals(kind()) || RETURNS.equals(kind())) {
            return;
        }
        boolean byCheque = isSettling() && cheque.isSelected();
        description.getEditor().setText(byCheque ? "Cheque payment from " + (bank.getText().isEmpty() ? "bank" : bank.getText()) : Texts.tr(KINDS.get(kind())));
    }

    /** The code of the chosen or typed customer or farmer; an empty text when there is none. */
    private String personCode() {
        CodeField field = isFarmerLoan() ? farmer : customer;
        return field.getChosen() == null ? Json.code(field.getTyped()) : Json.code(field.getText());
    }

    /** The customer or farmer in the database, or null. */
    private JsonObject person() {
        String code = personCode();
        Stream<JsonObject> people = (isFarmerLoan() ? suppliers : isCustomerLoan() ? customers : List.<JsonObject>of()).stream();
        return code.isEmpty() ? null : people.filter(record -> Json.code(record, isFarmerLoan() ? "code" : "short_name").equals(code)).findFirst().orElse(null);
    }

    private void personChosen() {
        checkLimit();
        showSmsNote();
        readTotal();
    }

    private void checkLimit() {
        double limit = isCustomerLoan() ? Json.number(person(), "credit_limit") : 0;
        boolean isTooMuch = limit > 0 && Json.number(amount.getText()) > limit;
        limitNote.setText(isTooMuch ? Texts.tr("මුදල ණය සීමාව ඉක්මවයි!") : "");
        save.setDisable(isTooMuch);
    }

    private void readTotal() {
        totalNote.setText("");
        String code = personCode();
        if (code.isEmpty() || !isCustomerLoan() && !isFarmerLoan()) {
            return;
        }
        JsonObject known = person();
        String encoded = URLEncoder.encode(code, StandardCharsets.UTF_8);
        String address = isFarmerLoan() ? "/farmers/" + encoded + "/loans-total"
            : known != null ? "/customers/" + Json.id(known) + "/loans-total" : "/customers-loans-total-by-name?name=" + encoded;
        session.run(() -> session.request("GET", address, null).getObject(), answer -> {
            if (code.equals(personCode())) {
                totalNote.setText(Texts.tr("මුළු ණය") + ": Rs. " + Ui.money(Math.abs(Json.number(answer, "total_amount"))));
            }
        }, problem -> totalNote.setText(Texts.tr("මුළු ණය") + ": " + Texts.tr("කියවිය නොහැක")));
    }

    // ------------------------------------------------------------------ SMS

    /** Who gets an SMS about the loan. A phone number can be entered for somebody who has none. */
    private void showSmsNote() {
        JsonObject known = person();
        String saved = PhoneNumber.mobile(Json.text(known, "telephone_no"));
        String typed = PhoneNumber.mobile(phone.getText());
        Ui.setShown(smsRow, editing == null && !personCode().isEmpty());
        Ui.setShown(phone, known != null && saved.isEmpty());
        if (known == null) {
            smsNote.setText(Texts.tr("දත්ත ගබඩාවේ නැති කේතයක් · SMS නොයැවේ"));
        } else if (!saved.isEmpty()) {
            smsNote.setText(Texts.tr("SMS ස්වයංක්‍රීයව යැවේ") + " → " + saved);
        } else if (!typed.isEmpty()) {
            smsNote.setText(Texts.tr("අංකය සුරැකී SMS යැවේ") + " → " + typed);
        } else {
            smsNote.setText(Texts.tr("දුරකථන අංකයක් නැත · SMS නොයැවේ"));
        }
    }

    // ------------------------------------------------------------------ saving

    private JsonObject form() {
        JsonObject known = isCustomerLoan() ? person() : null;
        return Json.object("loan_type", kind(), "settling_way", cheque.isSelected() ? "cheque" : "cash", "customer_id", known == null ? null : Json.id(known),
            "customer_short_name", isCustomerLoan() && known == null ? personCode() : "", "telephone_no", phone.isVisible() ? phone.getText() : "",
            "supplier_code", isFarmerLoan() && !personCode().isEmpty() ? personCode() : null, "bill_no", billNo.getText(), "amount", amount.getText(),
            "description", description.getEditor().getText(), "cheque_no", chequeNo.getText(), "bank", bank.getText(),
            "cheque_date", Ui.dateOf(chequeDate));
    }

    private void save() {
        if (amount.getText().isEmpty()) {
            Ui.focus(amount);
            return;
        }
        JsonObject body = form();
        String address = "/customers-loans";
        if (editing != null) {
            address += "/" + Json.id(editing);
            body.addProperty("_method", "PUT");
        } else {
            body.addProperty("send_sms", true);
        }
        String target = address;
        save.setDisable(true);
        session.save(() -> session.request("POST", target, body).getObject(), answer -> {
            save.setDisable(false);
            clear(description.getEditor().getText());
            answerNote.setText(Json.textOrEmpty(Json.child(answer, "sms"), "message"));
            start();
        }, problem -> {
            save.setDisable(false);
            Ui.message(Ui.windowOf(this), problem.getMessage());
        });
    }

    /** Empties the form. Kind, way of payment and description stay for the next entry. */
    private void clear(String keptDescription) {
        editing = null;
        table.setMarked(null);
        customer.setChosen(null);
        farmer.setChosen(null);
        for (TextField field : List.of(billNo, amount, chequeNo, bank, phone)) {
            field.clear();
        }
        chequeDate.setValue(LocalDate.now());
        answerNote.setText("");
        showFields();
        personChosen();
        description.getEditor().setText(keptDescription);
    }

    private void edit(JsonObject loan) {
        editing = loan;
        table.setMarked(Json.id(loan));
        kind.getToggles().stream().filter(toggle -> toggle.getUserData().equals(Json.text(loan, "loan_type"))).findFirst().ifPresent(kind::selectToggle);
        way.selectToggle("cheque".equals(Json.text(loan, "settling_way")) ? cheque : cash);
        if (isFarmerLoan()) {
            farmer.setChosen(Json.object("code", Json.text(loan, "supplier_code")));
        } else if (isCustomerLoan()) {
            long id = (long) Json.number(loan, "customer_id");
            customer.setChosen(customers.stream().filter(record -> Json.id(record) == id).findFirst()
                .orElse(Json.object("short_name", Json.textOrEmpty(loan, "customer_short_name"))));
        }
        billNo.setText(Json.textOrEmpty(loan, "bill_no"));
        amount.setText(Ui.plainNumber(Math.abs(Json.number(loan, "amount"))));
        chequeNo.setText(Json.textOrEmpty(loan, "cheque_no"));
        bank.setText(Json.textOrEmpty(loan, "bank"));
        String day = Json.textOrEmpty(loan, "cheque_date");
        chequeDate.setValue(day.length() >= 10 ? LocalDate.parse(day.substring(0, 10)) : LocalDate.now());
        showFields();
        personChosen();
        description.getEditor().setText(Json.textOrEmpty(loan, "description"));
        setVvalue(0);
    }

    private void delete(JsonObject loan) {
        if (Ui.confirm(Ui.windowOf(this), Texts.tr("මෙම වාර්තාව මකන්නද?") + "\n" + Json.textOrEmpty(loan, "description") + " · Rs. " + Json.textOrEmpty(loan, "display_amount"))) {
            session.save(() -> session.request("DELETE", "/customers-loans/" + Json.id(loan), null), answer -> start(),
                problem -> Ui.message(Ui.windowOf(this), Texts.tr("මැකීම අසාර්ථකයි.") + "\n" + problem.getMessage()));
        }
    }
}
