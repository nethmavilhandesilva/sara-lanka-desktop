package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.ApiResponse;
import lk.saralanka.desktop.data.Json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The billing screen: printed bills on the left, the bill in the middle, unprinted bills on the right.
 * F1 prints, F2 shows the bill, F5 holds it, F10 reads everything again.
 */
public class BillingView extends HBox implements Screen {

    private static final Logger LOG = Logger.getLogger(BillingView.class.getName());
    private static final Duration REFRESH_EVERY = Duration.seconds(4);
    private static final Duration TYPING_PAUSE = Duration.millis(300);
    private static final int PHONE_LENGTH = 10;
    private static final double PICTURE_SIZE = 64;
    private static final double SMALLEST_PAGE = 640;
    private static final double NAME_WIDTH = 300;
    /** Typed in the item field with Enter, these repeat the last item when no item has that code. */
    private static final List<String> REPEAT_KEYS = List.of("+", "0", "1", "2", "3");

    private final Session session;
    private final Settings settings;
    private final SalesModel model;
    private final BillPrinting printing;

    private List<JsonObject> customers = List.of();
    private List<JsonObject> items = List.of();
    private List<JsonObject> suppliers = List.of();
    private JsonObject editing;
    private boolean fixedPriceTyped;
    private boolean customerCleared;
    private boolean filling;
    private double loan;

    private final BillList printedList = new BillList(true, this::openBill);
    private final BillList unprintedList = new BillList(false, this::openBill);
    private final Label billNo = Ui.label("", "bill-number");
    private final Label total = Ui.label("", "bill-total");
    private final Label lastBill = Ui.shrinkingLabel("last-bill");
    /** Says which line is being changed; stands in the place of the last bill, so that nothing below it moves. */
    private final Label changing = Ui.shrinkingLabel("changing-note");
    private final Label toPay = Ui.label("", "to-pay");
    private final CheckBox bulkPrinting = new CheckBox("Bulk Printing");
    private final TextField phone = Ui.shrinking(Ui.numeric(Ui.field("07XXXXXXXX", 180, "entry-field")), 150);
    private final Button savePhone = Ui.button(Texts.tr("සුරකින්න"), this::savePhone, "primary-button");
    private final TextField customer = Ui.upperCase(Ui.field("", 130, "entry-field", "customer-field"));
    private final Label customerName = Ui.shrinkingLabel("field-label");
    private final ComboBox<String> customerChoice = new ComboBox<>();
    private final TextField fixedPrice = Ui.shrinking(Ui.numeric(Ui.field("", 120, "entry-field", "number-field")), 110);
    private final Label loanAmount = Ui.label("", "loan-amount");
    private final CodeField supplier = new CodeField("", 150, "short_letter", Texts.tr("කෙ අකුර"), "short_name", Texts.tr("කෙටි නම"),
        this::findSuppliers, record -> Json.textOrEmpty(record, Json.textOrEmpty(record, "short_name").isEmpty() ? "code" : "short_name"));
    private final CodeField item = new CodeField("", 260, "no", Texts.tr("කේතය"), "type", Texts.tr("අයිතමය"),
        this::findItems, record -> Json.textOrEmpty(record, "no") + " - " + Json.textOrEmpty(record, "type"));
    private final TextField weight = Ui.shrinking(Ui.numeric(Ui.field("", 110, "entry-field", "number-field")), 85);
    private final TextField price = Ui.shrinking(Ui.numeric(Ui.field("", 110, "entry-field", "number-field")), 85);
    private final TextField packs = Ui.shrinking(Ui.numeric(Ui.field("", 90, "entry-field", "number-field")), 65);
    private final PersonPicture customerPicture;
    private final PersonPicture supplierPicture;
    private final Label error = new Label();
    private final VBox refusedLines = new VBox(2);
    private final SaleTable table = new SaleTable(this::editLine, this::deleteLine, this::changeCustomerOfTicked);
    private final VBox summary = new VBox(10);
    private final Timeline refresh = new Timeline(new KeyFrame(REFRESH_EVERY, event -> refresh()));
    private final PauseTransition loanPause = new PauseTransition(TYPING_PAUSE);

    public BillingView(Session session, Settings settings) {
        this.session = session;
        this.settings = settings;
        model = new SalesModel(session, this::showBill);
        printing = new BillPrinting(session, settings, model, new BillPrinter(settings));
        customerPicture = new PersonPicture(session, "customers", PICTURE_SIZE);
        supplierPicture = new PersonPicture(session, "suppliers/profiles", PICTURE_SIZE);
        getStyleClass().add("billing");
        ScrollPane middle = new ScrollPane(buildMiddle());
        middle.setFitToWidth(true);
        middle.getStyleClass().add("bill-page");
        VBox.setVgrow(middle, Priority.ALWAYS);
        VBox page = new VBox(8, middle, buildActions());
        page.setMinWidth(SMALLEST_PAGE);
        HBox.setHgrow(page, Priority.ALWAYS);
        getChildren().addAll(printedList, page, unprintedList);
        connectFields();
        showBill();
        showLoan(0);
        showLastBill();
        showCustomerName();
    }

    /** Reads the data and puts the cursor in the customer field. */
    @Override
    public void start() {
        readList("/customers", list -> {
            customers = list;
            showCustomerName();
            customerChoice.setItems(FXCollections.observableArrayList(list.stream().map(c -> Json.textOrEmpty(c, "short_name")).collect(Collectors.toList())));
        });
        readList("/items", list -> items = list);
        readList("/suppliers", list -> suppliers = list);
        model.refresh();
        refresh.setCycleCount(Animation.INDEFINITE);
        refresh.play();
        applyCss(); // builds the page, so its fields can take the cursor
        customer.requestFocus();
    }

    @Override
    public void stop() {
        refresh.stop();
    }

    private void refresh() {
        if (!printing.isRunning()) {
            model.refresh();
        }
    }

    private void readList(String address, Consumer<List<JsonObject>> use) {
        session.run(() -> Json.objects(session.request("GET", address, null).getArray()), use,
            problem -> showError(Texts.tr("දත්ත කියවීමට නොහැකි විය.") + " " + problem.getMessage()));
    }

    // ------------------------------------------------------------------ layout

    private VBox buildMiddle() {
        bulkPrinting.setFocusTraversable(false);
        HBox top = new HBox(18, billNo, total, bulkPrinting, lastBill, changing);
        HBox phoneRow = new HBox(10, Ui.named(Texts.tr("දුරකථන අංකය"), phone), savePhone, loanAmount);
        customerChoice.setPrefWidth(160);
        customerChoice.setMinWidth(130);
        customerChoice.setPromptText(Texts.tr("පාරිභෝගිකයා තෝරන්න"));
        customerName.setMaxWidth(NAME_WIDTH);
        HBox codes = new HBox(10, customer, customerChoice);
        codes.setAlignment(Pos.CENTER_LEFT);
        HBox customerRow = new HBox(10, Ui.named(customerName, codes), Ui.named(Texts.tr("එකවර මිල"), fixedPrice));
        HBox lineRow = new HBox(8, Ui.named(Texts.tr("සැපයුම්කරු"), Ui.shrinking(supplier, 100)), Ui.named(Texts.tr("භාණ්ඩය"), Ui.shrinking(item, 170)),
            Ui.named(Texts.tr("බර(kg)"), weight), Ui.named(Texts.tr("මිල"), price), Ui.named(Texts.tr("අසුරුම්"), packs));
        top.setAlignment(Pos.CENTER_LEFT);
        for (HBox row : List.of(phoneRow, customerRow, lineRow)) {
            row.setAlignment(Pos.BOTTOM_LEFT);
        }
        error.setWrapText(true);
        error.getStyleClass().add("error-box");
        refusedLines.getStyleClass().add("error-box");
        showError(null);
        Ui.setShown(refusedLines, false);
        Ui.setShown(savePhone, false);
        HBox pictures = new HBox(10, new VBox(8, phoneRow, customerRow), Ui.spacer(), customerPicture, supplierPicture);
        VBox middle = new VBox(8, top, pictures, lineRow, error, refusedLines, table, summary);
        middle.getStyleClass().add("bill-form");
        return middle;
    }

    /** Below the page, so it is always visible: what the function keys do, and the amount to pay. */
    private HBox buildActions() {
        VBox amount = new VBox(Ui.label(Texts.tr("ගෙවීමට ඇති මුදල"), "field-label"), toPay);
        amount.setAlignment(Pos.CENTER_RIGHT);
        HBox strip = new HBox(Ui.button("F1 " + Texts.tr("මුද්‍රණය"), () -> act(KeyCode.F1), "print-button"),
            Ui.button("F2 " + Texts.tr("පෙරදසුන"), () -> act(KeyCode.F2)), Ui.button("F5 " + Texts.tr("රඳවන්න"), () -> act(KeyCode.F5)),
            Ui.button("F10 " + Texts.tr("නැවුම්"), () -> act(KeyCode.F10)), Ui.spacer(), amount);
        strip.getChildren().forEach(node -> node.setFocusTraversable(false));
        strip.getStyleClass().add("action-strip");
        return strip;
    }

    private void showError(String message) {
        error.setText(message);
        Ui.setShown(error, message != null);
    }

    /** Shows the lists, the lines and the totals as they are now. */
    private void showBill() {
        List<JsonObject> bill = model.getBill();
        printedList.update(model.getSales(), model.getPrinting(), model.getPrintedKey());
        unprintedList.update(model.getSales(), model.getPrinting(), model.getUnprintedCustomer());
        table.show(bill);
        Ui.setShown(table, !bill.isEmpty());
        double sum = bill.stream().mapToDouble(SaleTable::totalOf).sum();
        billNo.setText(Texts.tr("බිල් අං:") + " " + (model.getBillNo().isEmpty() ? "-" : model.getBillNo()));
        total.setText(Texts.tr("මුළු විකුණුම්: Rs.") + " " + Ui.money(sum));
        if (customer.getText().isEmpty() && !customerCleared && !bill.isEmpty()) {
            fill(customer, Json.textOrEmpty(bill.get(0), "customer_code"));
        }
        toPay.setText("Rs. " + Ui.money(sum));
        showChanging();
        summary.getChildren().clear();
        if (!bill.isEmpty()) {
            summary.getChildren().add(itemSummary(bill));
            if (editing != null && Json.array(editing, "breakdown_history").size() > 1) {
                summary.getChildren().add(breakdown(editing));
            }
        }
    }

    /** Shows which line is being changed. */
    private void showChanging() {
        changing.setText(editing == null ? "" : Texts.tr("වෙනස් කරන පේළිය") + ": " + textOf(editing));
        Ui.setShown(changing, editing != null);
        Ui.setShown(lastBill, editing == null);
        table.setMarked(editing == null ? null : Json.id(editing));
    }

    /** For example "Carrot · 11.3 kg · Rs. 1,130.00". */
    private static String textOf(JsonObject sale) {
        return Json.textOrEmpty(sale, "item_name") + " · " + Ui.weight(Json.number(sale, "weight")) + " kg · Rs. " + Ui.money(SaleTable.totalOf(sale));
    }

    private static VBox itemSummary(List<JsonObject> bill) {
        Map<String, double[]> byItem = new LinkedHashMap<>();
        for (JsonObject sale : bill) {
            double[] sums = byItem.computeIfAbsent(Json.textOrEmpty(sale, "item_name"), name -> new double[2]);
            sums[0] += Json.number(sale, "weight");
            sums[1] += Json.integer(sale, "packs");
        }
        FlowPane entries = new FlowPane(24, 6);
        byItem.forEach((name, sums) -> entries.getChildren().add(Ui.label(name + ": " + Ui.weight(sums[0]) + "kg/" + (int) sums[1] + "p", "item-sum")));
        VBox box = new VBox(4, Ui.label(Texts.tr("භාණ්ඩ සාරාංශය"), "item-summary-title"), entries);
        box.getStyleClass().add("item-summary");
        return box;
    }

    /** The single weighings of a line that was entered without a price. */
    private static VBox breakdown(JsonObject sale) {
        VBox box = new VBox(4);
        box.getStyleClass().add("breakdown");
        for (JsonObject entry : Json.objects(sale, "breakdown_history")) {
            box.getChildren().add(new HBox(30, Ui.label(Json.textOrEmpty(entry, "time")), Ui.label(Ui.money(Json.number(entry, "weight")) + " kg"),
                Ui.label(Json.textOrEmpty(entry, "packs"))));
        }
        box.getChildren().add(Ui.label(Texts.tr("එකතුව:") + " " + Ui.money(Json.number(sale, "weight")) + "kg / " + Json.textOrEmpty(sale, "packs") + "p"));
        return box;
    }

    private void showLastBill() {
        JsonObject last = settings.getObject(Settings.LAST_BILL);
        lastBill.setText(last == null ? "" : Texts.tr("අවසන් බිල් එකතුව: Rs.") + " " + Ui.money(Json.number(last, "total")) + " (#" + Json.text(last, "billNo") + ")");
    }

    // ------------------------------------------------------------------ fields

    private void connectFields() {
        onEnter(phone, () -> Ui.focus(customer));
        onEnter(customer, this::customerEntered);
        supplier.setWhenDone(() -> Ui.focus(item));
        item.setWhenDone(this::itemEntered);
        onEnter(fixedPrice, () -> Ui.focus(supplier));
        onEnter(weight, this::weightEntered);
        onEnter(price, () -> Ui.focus(packs));
        onEnter(packs, this::saveLine);
        supplier.setWhenChosen(() -> supplierPicture.show(supplier.getChosen()));
        phone.textProperty().addListener((property, before, text) -> showPhoneButton());
        customer.textProperty().addListener((property, before, text) -> customerTyped(text));
        customerChoice.setOnAction(event -> customerChosen());
        fixedPrice.textProperty().addListener((property, before, text) -> {
            if (!filling) {
                fixedPriceTyped = true;
                fill(price, text);
            }
        });
        price.textProperty().addListener((property, before, text) -> {
            if (!filling) {
                fixedPriceTyped = false;
                fill(fixedPrice, text);
            }
        });
        loanPause.setOnFinished(event -> readLoan(customer.getText().trim()));
        addEventFilter(KeyEvent.KEY_PRESSED, this::shortcut);
    }

    private static void onEnter(TextField field, Runnable action) {
        field.setOnAction(event -> action.run());
    }

    /** Sets a field without the effects of typing in it. */
    private void fill(TextField field, String text) {
        boolean before = filling;
        filling = true;
        field.setText(text);
        filling = before;
    }

    private void shortcut(KeyEvent event) {
        if (act(event.getCode())) {
            event.consume();
        }
    }

    /** What a function key or its button does. Returns false for any other key. */
    private boolean act(KeyCode key) {
        if (key == KeyCode.F1) {
            session.afterSaving(this::printBill);
        } else if (key == KeyCode.F2) {
            showPreview();
        } else if (key == KeyCode.F5) {
            session.afterSaving(this::holdBill);
        } else if (key == KeyCode.F10) {
            clearScreen();
            start();
        } else {
            return false;
        }
        return true;
    }

    private void customerTyped(String text) {
        showPhoneButton();
        showCustomerName();
        customerPicture.show(findCustomer(text));
        if (filling) {
            return;
        }
        customerCleared = text.isEmpty();
        String code = text.trim();
        if (!code.isEmpty() && model.hasUnprinted(code) && !isNewBillOf(code)) {
            model.select(null, code);
        } else if (model.getUnprintedCustomer() != null) {
            model.select(null, null);
        }
        loanPause.stop();
        if (code.isEmpty()) {
            showLoan(0);
        } else {
            loanPause.playFromStart();
        }
    }

    /** The lines being typed are already on the screen; only held ones must be opened. */
    private boolean isNewBillOf(String code) {
        return model.getUnprinted().stream().noneMatch(sale -> "N".equals(Json.text(sale, "bill_printed")) && code.equals(Json.text(sale, "customer_code")));
    }

    private void customerEntered() {
        String code = customer.getText().trim();
        if (findCustomer(code) != null) {
            loanPause.stop();
            readLoan(code);
        }
        Ui.focus(supplier);
    }

    private void customerChosen() {
        String code = customerChoice.getValue();
        if (code == null || filling) {
            return;
        }
        fill(customer, code);
        customerCleared = false;
        model.select(null, model.hasUnprinted(code) ? code : null);
        readLoan(code);
        Ui.focus(fixedPrice);
    }

    private JsonObject findCustomer(String code) {
        return customers.stream().filter(record -> Json.code(record, "short_name").equals(Json.code(code))).findFirst().orElse(null);
    }

    /** The name stands beside the title of the field, so no field moves when it changes. */
    private void showCustomerName() {
        String name = Json.textOrEmpty(findCustomer(customer.getText()), "name");
        customerName.setText(Texts.tr("පාරිභෝගික කේතය") + (name.isEmpty() ? "" : " · " + name));
    }

    private List<JsonObject> findSuppliers(String text) {
        List<JsonObject> byLetter = suppliers.stream().filter(s -> Json.code(s, "short_letter").startsWith(text))
            .sorted(Comparator.comparing((JsonObject s) -> !Json.code(s, "short_letter").equals(text))).collect(Collectors.toList());
        List<JsonObject> byName = suppliers.stream().filter(s -> !byLetter.contains(s) && Json.code(s, "short_name").startsWith(text)).collect(Collectors.toList());
        return Stream.concat(byLetter.stream(), byName.stream()).collect(Collectors.toList());
    }

    /** Items with letters come before items with numbers. */
    private List<JsonObject> findItems(String text) {
        return items.stream().filter(record -> Json.code(record, "no").startsWith(text))
            .sorted(Comparator.comparing((JsonObject record) -> Json.isNumeric(record, "no")).thenComparing(record -> Json.code(record, "no")))
            .collect(Collectors.toList());
    }

    private void itemEntered() {
        List<JsonObject> bill = model.getBill();
        if (item.getChosen() == null && REPEAT_KEYS.contains(item.getTyped()) && !bill.isEmpty()) {
            item.setChosen(Json.object("no", Json.text(bill.get(0), "item_code"), "type", Json.text(bill.get(0), "item_name")));
        }
        Ui.focus(weight);
    }

    private void weightEntered() {
        if (weight.getText().trim().isEmpty()) {
            showError(Texts.tr("කරුණාකර බර ඇතුළත් කරන්න"));
            Ui.focus(weight);
        } else if (Json.number(weight.getText()) <= 0) {
            showError(Texts.tr("කරුණාකර වලංගු බරක් ඇතුළත් කරන්න"));
            Ui.focus(weight);
        } else {
            Ui.focus(price);
        }
    }

    // ------------------------------------------------------------------ phone number and loan

    private void showPhoneButton() {
        Ui.setShown(savePhone, phone.getText().length() == PHONE_LENGTH && !customer.getText().trim().isEmpty());
    }

    private void savePhone() {
        JsonObject body = Json.object("short_name", customer.getText().trim(), "telephone_no", phone.getText());
        session.run(() -> session.request("POST", "/customers/check-or-create", body), answer -> Ui.setShown(savePhone, false),
            problem -> Ui.message(Ui.windowOf(this), Texts.tr("දුරකථන අංකය සුරැකීමට නොහැකි විය. නැවත උත්සාහ කරන්න.")));
    }

    private void showLoan(double amount) {
        loan = amount;
        showLoanText("Rs. " + Ui.money(Math.abs(amount)));
    }

    private void showLoanText(String text) {
        loanAmount.setText(Texts.tr("ණය මුදල") + ":  " + text);
    }

    /** Only the answer for the customer on the screen is shown; an older one that arrives late is ignored. */
    private void readLoan(String code) {
        loan = 0;
        showLoanText("…");
        session.run(() -> printing.readLoan(code), amount -> {
            if (code.equals(customer.getText().trim())) {
                showLoan(amount);
            }
        }, problem -> {
            LOG.log(Level.FINE, "No loan amount", problem);
            if (code.equals(customer.getText().trim())) {
                showLoanText(Texts.tr("කියවිය නොහැක"));
            }
        });
    }

    // ------------------------------------------------------------------ saving lines

    private void saveLine() {
        if (!isComplete()) {
            return;
        }
        if (editing == null && model.getPrintedKey() != null) {
            showError(Texts.tr("මුද්‍රණය කළ බිලට නව වාර්තා එක් කළ නොහැක"));
            return;
        }
        String customerCode = customer.getText().trim();
        JsonObject known = findCustomer(customerCode);
        String supplierCode = supplier.getChosen() != null ? Json.code(supplier.getChosen(), "code") : supplier.getTyped();
        double lineWeight = Json.number(weight.getText());
        double linePrice = Json.number(price.getText());
        JsonObject line = Json.object("supplier_code", supplierCode, "customer_code", customerCode, "customer_name", known == null ? "" : Json.text(known, "name"),
            "item_code", Json.text(item.getChosen(), "no"), "item_name", Json.text(item.getChosen(), "type"), "weight", lineWeight, "price_per_kg", linePrice,
            "pack_due", 0, "total", lineWeight * linePrice, "packs", (int) Json.number(packs.getText()), "given_amount", null,
            "update_related_price", fixedPriceTyped);
        if (editing != null) {
            line.add("given_amount", editing.get("given_amount"));
            sendEdit(Json.id(editing), line);
        } else {
            if (model.getUnprintedCustomer() != null) {
                line.addProperty("bill_printed", "N");
            }
            sendNewLine(line);
        }
        clearLine();
        Ui.focus(supplier);
    }

    private boolean isComplete() {
        String missing = null;
        TextField field = null;
        if (customer.getText().trim().isEmpty()) {
            missing = Texts.tr("පාරිභෝගික කේතය");
            field = customer;
        } else if (supplier.getText().trim().isEmpty()) {
            missing = Texts.tr("සැපයුම්කරු කේතය");
            field = supplier;
        } else if (item.getChosen() == null) {
            missing = Texts.tr("භාණ්ඩය");
            field = item;
        } else if (weight.getText().trim().isEmpty()) {
            missing = Texts.tr("බර");
            field = weight;
        } else if (packs.getText().trim().isEmpty()) {
            missing = Texts.tr("මලු");
            field = packs;
        }
        showError(missing == null ? null : Texts.tr("කරුණාකර") + " " + missing + " " + Texts.tr("ඇතුළත් කරන්න"));
        if (field != null) {
            Ui.focus(field);
        }
        return missing == null;
    }

    private void sendNewLine(JsonObject line) {
        line.addProperty("client_key", UUID.randomUUID().toString()); // sent again with the same key, it is saved once
        JsonObject body = Json.object("lines", List.of(line));
        session.save(() -> session.request("POST", "/sales/bulk-store", body), answer -> {
            JsonObject result = Json.objects(answer.getObject(), "results").get(0);
            if (Json.isTrue(result, "ok") && Json.child(result, "sale") != null) {
                model.put(List.of(Json.child(result, "sale")));
            } else if (!Json.isTrue(result, "ok")) {
                showRefused(line, Json.text(result, "error"));
            }
        }, problem -> showRefused(line, problem.getMessage()));
    }

    /** A line that could not be saved stays listed until the cashier closes the message. */
    private void showRefused(JsonObject line, String reason) {
        if (refusedLines.getChildren().isEmpty()) {
            Button close = Ui.button("✕", () -> {
                refusedLines.getChildren().clear();
                Ui.setShown(refusedLines, false);
            });
            refusedLines.getChildren().add(new HBox(Ui.label(Texts.tr("මෙම වාර්තා සුරැකුණේ නැත, නැවත ඇතුළත් කරන්න:")), Ui.spacer(), close));
        }
        refusedLines.getChildren().add(Ui.label(String.join(" / ", Json.text(line, "customer_code"), Json.text(line, "supplier_code"),
            Json.text(line, "item_code"), Json.text(line, "weight") + "kg: " + reason)));
        Ui.setShown(refusedLines, true);
    }

    private void sendEdit(long id, JsonObject line) {
        editing = null;
        session.save(() -> session.request("PUT", "/sales/" + id, line), answer -> model.put(salesOf(answer)), problem -> showError(problem.getMessage()));
    }

    private static List<JsonObject> salesOf(ApiResponse answer) {
        JsonObject data = answer.getObject();
        for (String field : List.of("sale", "data")) {
            if (Json.child(data, field) != null) {
                return List.of(Json.child(data, field));
            }
        }
        return Json.objects(data, "sales");
    }

    // ------------------------------------------------------------------ editing and deleting lines

    /** A click opens the line for editing; a second click closes it again. */
    private void editLine(JsonObject sale) {
        if (editing != null && Json.id(editing) == Json.id(sale)) {
            clearLine();
            supplier.setChosen(null);
            showBill();
            Ui.focus(supplier);
            return;
        }
        editing = sale;
        fixedPriceTyped = false;
        fill(customer, Json.textOrEmpty(sale, "customer_code"));
        supplier.setChosen(supplierOf(sale));
        supplierPicture.show(supplier.getChosen());
        item.setChosen(Json.object("no", Json.text(sale, "item_code"), "type", Json.text(sale, "item_name")));
        fill(weight, Json.textOrEmpty(sale, "weight"));
        fill(price, Json.number(sale, "price_per_kg") == 0 ? "" : Json.text(sale, "price_per_kg"));
        fill(fixedPrice, price.getText());
        fill(packs, Json.textOrEmpty(sale, "packs"));
        showBill();
        Ui.focus(weight);
    }

    private JsonObject supplierOf(JsonObject sale) {
        String code = Json.code(sale, "supplier_code");
        return suppliers.stream().filter(record -> Json.code(record, "code").equals(code)).findFirst()
            .orElse(Json.object("code", code, "short_name", code));
    }

    private void deleteLine(JsonObject sale) {
        if (!Ui.confirm(Ui.windowOf(this), Texts.tr("මෙම පේළිය මකන්නද?") + "\n" + textOf(sale))) {
            return;
        }
        long id = Json.id(sale);
        session.save(() -> session.request("DELETE", "/sales/" + id, null), answer -> {
            model.remove(id);
            if (editing != null && Json.id(editing) == id) {
                clearLine();
            }
        }, problem -> showError(problem.getMessage()));
    }

    /** Right click: the ticked lines get another customer. */
    private void changeCustomerOfTicked() {
        List<JsonObject> ticked = table.getTicked();
        TextInputDialog dialog = new TextInputDialog();
        dialog.initOwner(Ui.windowOf(this));
        dialog.setTitle(Texts.tr("පාරිභෝගිකයා වෙනස් කරන්න"));
        dialog.setHeaderText(Texts.tr("ගනුදෙනුකරු") + ": " + listOf(ticked, "customer_code") + "\n" + Texts.tr("භාණ්ඩය") + ": "
            + listOf(ticked, "item_code") + "\n" + Texts.tr("තෝරාගත් පේළි") + ": " + ticked.size());
        dialog.setContentText(Texts.tr("නව පාරිභෝගික කේතය"));
        Ui.upperCase(dialog.getEditor());
        dialog.getDialogPane().getButtonTypes().setAll(Ui.okButton(), Ui.cancelButton());
        dialog.showAndWait().map(String::trim).filter(code -> !code.isEmpty()).ifPresent(code -> {
            JsonObject body = Json.object("transaction_ids", ticked.stream().map(Json::id).collect(Collectors.toList()), "customer_code", code);
            session.save(() -> session.request("PUT", "/sales/bulk-update-supplier", body), answer -> {
                clearScreen();
                model.put(Json.objects(answer.getObject(), "sales"));
                model.refresh();
            }, problem -> Ui.message(Ui.windowOf(this), Texts.tr("යාවත්කාලීන කිරීම අසාර්ථක විය.") + "\n" + problem.getMessage()));
        });
    }

    private static String listOf(List<JsonObject> sales, String field) {
        return sales.stream().map(sale -> Json.textOrEmpty(sale, field)).distinct().collect(Collectors.joining(", "));
    }

    // ------------------------------------------------------------------ whole bills

    /** A click in one of the lists opens the bill; a second click closes it. */
    private void openBill(BillList.Entry bill) {
        boolean printed = bill.getBillNo() != null;
        boolean isOpen = bill.getKey().equals(printed ? model.getPrintedKey() : model.getUnprintedCustomer());
        clearScreen();
        if (isOpen) {
            return;
        }
        fill(customer, bill.getCustomer());
        JsonObject known = findCustomer(bill.getCustomer());
        fill(phone, known == null ? "" : Json.textOrEmpty(known, "telephone_no"));
        model.select(printed ? bill.getKey() : null, printed ? null : bill.getCustomer());
        readLoan(bill.getCustomer());
        Ui.focus(supplier);
    }

    /** Empties the fields of the line; customer and supplier stay for the next one. */
    private void clearLine() {
        editing = null;
        fixedPriceTyped = false;
        item.setChosen(null);
        for (TextField field : List.of(weight, price, fixedPrice, packs)) {
            fill(field, "");
        }
        showChanging();
    }

    private void clearScreen() {
        loanPause.stop();
        clearLine();
        supplier.setChosen(null);
        supplierPicture.show(null);
        fill(customer, "");
        fill(phone, "");
        filling = true;
        customerChoice.setValue(null);
        filling = false;
        customerCleared = false;
        showLoan(0);
        showError(null);
        model.select(null, null);
        customer.requestFocus();
    }

    /** F5: the bill goes to the unprinted list. A printed bill is only closed. */
    private void holdBill() {
        List<JsonObject> lines = model.getPrintedKey() != null ? List.of() : model.getUnprinted();
        if (!lines.isEmpty()) {
            printing.hold(lines.stream().map(Json::id).collect(Collectors.toList()), () -> showError(Texts.tr("බිල රඳවා ගැනීම (F5) අසාර්ථකයි. නැවත F5 ඔබන්න.")));
        }
        clearScreen();
    }

    /** F2: shows the bill as F1 would print it. */
    private void showPreview() {
        List<JsonObject> lines = model.getBill();
        if (!lines.isEmpty()) {
            Bill bill = new Bill(model.getBillNo().isEmpty() ? "N/A" : model.getBillNo(), Json.textOrEmpty(lines.get(0), "customer_code"), loan, lines,
                bulkPrinting.isSelected());
            if (new BillPreview(Ui.windowOf(this), new BillPrinter(settings).layOut(bill), KeyCode.F1).showAndAsk()) {
                printBill();
            }
        }
    }

    /** F1: the bill leaves the screen at once and is printed in the background, so the next one can be entered. */
    private void printBill() {
        List<JsonObject> lines = new ArrayList<>(model.getBill());
        if (lines.isEmpty()) {
            Ui.message(Ui.windowOf(this), Texts.tr("මුද්‍රණය කිරීමට දත්ත නොමැත!"));
            clearScreen();
            return;
        }
        if (lines.stream().anyMatch(sale -> Json.number(sale, "price_per_kg") == 0)) {
            Ui.message(Ui.windowOf(this), Texts.tr("මිල 0 ලෙස ඇති අයිතම මුද්‍රණය කළ නොහැක."));
            return;
        }
        Collections.reverse(lines); // in the order they were entered
        String printedKey = model.getPrintedKey();
        String unprintedCustomer = model.getUnprintedCustomer();
        String phoneNo = phone.getText();
        printing.print(lines, phoneNo, bulkPrinting.isSelected(), Ui.windowOf(this), this::showLastBill, problem -> {
            String message = problem;
            if (printedKey == null && (model.isNextBillStarted() || !customer.getText().isEmpty())) {
                // The next bill is already being typed: the two must not be mixed
                printing.hold(lines.stream().map(Json::id).collect(Collectors.toList()), () -> showError(Texts.tr("බිල රඳවා ගැනීම (F5) අසාර්ථකයි. නැවත F5 ඔබන්න.")));
                message += "\n\n" + Json.text(lines.get(0), "customer_code") + ": " + Texts.tr("බිල මුද්‍රණය නොකළ ලැයිස්තුවට යවන ලදී.");
            } else {
                model.select(printedKey, unprintedCustomer);
            }
            Ui.message(Ui.windowOf(this), message);
        });
        clearScreen();
    }
}
