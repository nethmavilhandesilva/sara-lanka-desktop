package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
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
import lk.saralanka.desktop.data.ApiException;
import lk.saralanka.desktop.data.Json;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Supplier billing: printed supplier bills on the left, the chosen bill in the middle, suppliers with unprinted lines on
 * the right. F2 shows the bill, F4 prints it. Printing an unprinted bill gives it its number.
 *
 * The bills of both lists are read ahead, so a clicked bill is shown at once. It is still read again before it is printed.
 */
class SupplierView extends VBox implements Screen {

    private static final Logger LOG = Logger.getLogger(SupplierView.class.getName());
    private static final Duration REFRESH_EVERY = Duration.seconds(8);
    /** How many bills are read ahead at the same time; the web server has other work too. */
    private static final int READERS = 3;
    private static final double PICTURE_SIZE = 60;
    private static final double SMALLEST_PAGE = 700;
    private static final double SMALLEST_ITEM = 80;
    private static final String PAPER = "supplierPaper";
    private static final String BULK = "supplierBulkPrint";
    private static final String SIZE = "supplierBillSize";
    private static final String SIZE_4_INCH = "4inch";

    private final Session session;
    private final Settings settings;
    private final BillPrinter printer;

    // The bill on the screen
    private String supplier;
    private String billNo;
    private List<JsonObject> lines = List.of();
    private double advance;
    private double loan;
    /** The server has not confirmed the lines yet. They may already be shown as they were read ahead. */
    private boolean loading;
    private JsonObject shown = new JsonObject();
    private boolean printWhenLoaded;
    private boolean printing;
    /** The amount in the field for the payment is saved together with the bill. */
    private boolean savesPayment;
    /** Grows when another bill is opened; an answer for an earlier bill is then ignored. */
    private int opened;
    private String summaryVersion = "";
    private boolean refreshing;
    private boolean stopped;
    /** The bills that were read ahead or are waiting for it. */
    private final Set<String> readAhead = new HashSet<>();
    private final Deque<String> waiting = new ArrayDeque<>();
    private int readers;

    private final SupplierList printedList = new SupplierList(true, "මුද්‍රණය කළ", bill -> open(Json.text(bill, "supplier_code"), Json.text(bill, "supplier_bill_no")));
    private final SupplierList unprintedList = new SupplierList(false, "මුද්‍රණය නොකළ", bill -> open(Json.text(bill, "supplier_code"), null));
    private final Label title = Ui.label("", "bill-number");
    private final TextField phone = Ui.shrinking(Ui.field(Texts.tr("දුරකථන අංකය..."), 200, "entry-field"), 150);
    private final Label phoneNote = Ui.label("", "note");
    private final PersonPicture picture;
    private final RecordTable table = new RecordTable();
    private final RecordTable items = new RecordTable();
    private final FlowPane totals = new FlowPane(28, 6);
    private final TextField advanceAmount = Ui.numeric(Ui.field("0.00", 180, "entry-field", "number-field"));
    private final TextField paying = Ui.numeric(Ui.field("0.00", 180, "entry-field", "number-field"));
    private final Label payNote = Ui.shrinkingLabel("field-label");
    private final Label billTotal = Ui.label("", "to-pay");
    private final Button print = Ui.button("", this::print, "print-button");
    private final Button preview = Ui.button("F2 " + Texts.tr("පෙරදසුන"), this::showPreview);
    private final HBox payRow = new HBox(10);
    private final VBox details = new VBox(12);
    private final Timeline refresh = new Timeline(new KeyFrame(REFRESH_EVERY, event -> refreshLists()));

    /** @param showLoans opens the payments for printed bills */
    SupplierView(Session session, Settings settings, Runnable showLoans) {
        this.session = session;
        this.settings = settings;
        printer = new BillPrinter(settings);
        picture = new PersonPicture(session, "suppliers/profiles", PICTURE_SIZE);
        HBox columns = new HBox();
        columns.getStyleClass().addAll("billing", "supplier-page");
        VBox.setVgrow(columns, Priority.ALWAYS);
        buildTables();
        ScrollPane middle = new ScrollPane(buildMiddle());
        middle.setFitToWidth(true);
        middle.getStyleClass().add("bill-page");
        VBox.setVgrow(middle, Priority.ALWAYS);
        VBox page = new VBox(8, middle, buildPayment());
        page.setMinWidth(SMALLEST_PAGE);
        HBox.setHgrow(page, Priority.ALWAYS);
        columns.getChildren().addAll(printedList, page, unprintedList);
        getChildren().addAll(buildHeading(showLoans), columns);
        addEventFilter(KeyEvent.KEY_PRESSED, this::shortcut);
        close();
    }

    // ------------------------------------------------------------------ layout

    private void buildTables() {
        table.addTicks();
        table.addColumn(Texts.tr("බිල් අං:"), 70, line -> Json.textOrEmpty(line, Json.textOrEmpty(line, "bill_no").isEmpty() ? "supplier_bill_no" : "bill_no"));
        table.addColumn(Texts.tr("ගනුදෙ"), 80, "customer_code");
        table.addColumn(Texts.tr("අයිත"), 120, "item_name").setMinWidth(SMALLEST_ITEM);
        table.addNumberColumn(Texts.tr("අසුරුම්"), 60, line -> Json.textOrEmpty(line, "packs"));
        table.addNumberColumn(Texts.tr("බර"), 80, line -> Ui.weight(Json.number(line, "weight")));
        table.addNumberColumn(Texts.tr("ගනුදෙ මිල"), 80, line -> Ui.money(Json.number(line, "price_per_kg")));
        table.addNumberColumn(Texts.tr("සැපයුම් මිල"), 80, line -> Ui.money(Json.number(line, "SupplierPricePerKg")));
        table.addNumberColumn(Texts.tr("ගනුදෙ එක"), 100, line -> Ui.money(SupplierBill.grossOf(line)));
        table.addNumberColumn(Texts.tr("සැපයුම් එක"), 100, line -> Ui.money(Json.number(line, "SupplierTotal")));
        table.addNumberColumn(Texts.tr("කොමි"), 80, line -> Ui.money(SupplierBill.commissionOf(line)));
        table.setWhenClicked(table::toggle);
        table.setWhenRightClicked(this::changeCodesOfTicked);
        items.addColumn(Texts.tr("අයිතමය නම"), 200, "item_name");
        items.addNumberColumn(Texts.tr("බර(kg)"), 120, item -> Ui.weight(Json.number(item, "weight")));
        items.addNumberColumn(Texts.tr("මලු"), 100, item -> String.valueOf(Json.integer(item, "packs")));
    }

    private VBox buildMiddle() {
        phone.setOnAction(event -> savePhone());
        HBox head = new HBox(14, title, phone, phoneNote, Ui.spacer(), picture);
        HBox advanceRow = new HBox(12, Ui.label(Texts.tr("අත්තිකාරම් ඇතුලත් කරන්න (Advance Entry)"), "amber-text"), advanceAmount,
            Ui.button(Texts.tr("අත්තිකාරම සුරකින්න"), this::saveAdvance, "primary-button"));
        advanceAmount.setOnAction(event -> saveAdvance());
        head.setAlignment(Pos.CENTER_LEFT);
        advanceRow.setAlignment(Pos.CENTER_LEFT);
        details.getChildren().addAll(totals, items, advanceRow);
        VBox middle = new VBox(12, head, table, details);
        middle.getStyleClass().add("bill-form");
        return middle;
    }

    /** Below the page, so it is always visible: what is paid now, the total and the buttons. */
    private VBox buildPayment() {
        paying.setOnAction(event -> payAndPrint());
        payRow.getChildren().addAll(Ui.label(Texts.tr("ගෙවූ මුදල (Paid):"), "strong-text"), paying, payNote, Ui.spacer(),
            Ui.label(Texts.tr("තෝරාගත් බිල් එකතුව (Selected Bill Total)"), "strong-text"), billTotal);
        payRow.setAlignment(Pos.CENTER_LEFT);
        print.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(print, Priority.ALWAYS);
        HBox buttons = new HBox(8, preview, print);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox strip = new VBox(payRow, buttons);
        strip.getStyleClass().add("action-strip");
        return strip;
    }

    private HBox buildHeading(Runnable showLoans) {
        ComboBox<String> paper = new ComboBox<>();
        paper.getItems().addAll("Thermal", "A4 Paper");
        paper.getSelectionModel().select(isA4() ? 1 : 0);
        Button size = Ui.button("", () -> { });
        size.setText(sizeText());
        size.setOnAction(event -> {
            settings.set(SIZE, isFourInch() ? null : SIZE_4_INCH);
            size.setText(sizeText());
        });
        Ui.setShown(size, !isA4());
        paper.setOnAction(event -> {
            settings.set(PAPER, paper.getSelectionModel().getSelectedIndex() == 1 ? BillPrinter.PAPER_A4 : BillPrinter.PAPER_THERMAL);
            Ui.setShown(size, !isA4());
        });
        CheckBox bulk = new CheckBox("Bulk Printing");
        bulk.setSelected(isBulk());
        bulk.setOnAction(event -> settings.set(BULK, String.valueOf(bulk.isSelected())));
        HBox options = new HBox(12, Ui.label(Texts.tr("සැපයුම්කරු බිල්පත"), "screen-title"), Ui.spacer(),
            Ui.button(Texts.tr("සැපයුම්කරු ණය"), showLoans, "pink-button"), paper, size, bulk);
        options.setAlignment(Pos.CENTER_LEFT);
        options.getStyleClass().add("page-heading");
        options.getChildren().forEach(node -> node.setFocusTraversable(false));
        return options;
    }

    private String sizeText() {
        return Texts.tr("ප්‍රමාණය") + ": " + (isFourInch() ? "4inch" : "3inch");
    }

    private boolean isA4() {
        return BillPrinter.PAPER_A4.equals(settings.get(PAPER, BillPrinter.PAPER_A4));
    }

    private boolean isFourInch() {
        return SIZE_4_INCH.equals(settings.get(SIZE, ""));
    }

    private boolean isBulk() {
        return Boolean.parseBoolean(settings.get(BULK, "true"));
    }

    // ------------------------------------------------------------------ lists

    @Override
    public void start() {
        refreshLists();
        refresh.setCycleCount(Animation.INDEFINITE);
        refresh.play();
    }

    @Override
    public void stop() {
        refresh.stop();
        stopped = true;
    }

    /** Reads the side lists. The answer has no lists when nothing changed. */
    private void refreshLists() {
        if (refreshing || printing) {
            return;
        }
        refreshing = true;
        session.run(() -> session.request("GET", "/suppliers/screen?summary_v=" + summaryVersion, null).getObject(), answer -> {
            refreshing = false;
            JsonObject summary = Json.child(answer, "summary");
            if (summary != null && !printing) {
                printedList.update(Json.objects(summary, "printed"));
                unprintedList.update(Json.objects(summary, "unprinted"));
                addReadAhead(Json.objects(summary, "unprinted"));
                addReadAhead(Json.objects(summary, "printed"));
            }
            summaryVersion = printing ? "" : Json.textOrEmpty(answer, "summary_v");
        }, problem -> {
            refreshing = false;
            LOG.log(Level.FINE, "Lists not refreshed", problem);
        });
    }

    private void addReadAhead(List<JsonObject> bills) {
        for (JsonObject bill : bills) {
            String query = query(Json.textOrEmpty(bill, "supplier_code"), Json.text(bill, "supplier_bill_no"));
            if (readAhead.add(query)) {
                waiting.add(query);
            }
        }
        while (readers < READERS && !waiting.isEmpty()) {
            readers++;
            readNext();
        }
    }

    /** Reads the waiting bills one after the other. The program keeps them, so nothing is done with the answer here. */
    private void readNext() {
        String query = stopped ? null : waiting.poll();
        if (query == null) {
            readers--;
            return;
        }
        session.run(() -> session.request("GET", "/suppliers/screen?summary=0&" + query, null), answer -> readNext(), problem -> {
            readAhead.remove(query); // tried again with the next change of the lists
            readNext();
        });
    }

    // ------------------------------------------------------------------ the chosen bill

    private static String query(String supplierCode, String number) {
        return "supplier=" + encode(supplierCode) + (number == null ? "" : "&bill=" + encode(number));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Opens a bill: shown at once as it was read ahead, and always read again, so a bill is never printed from old lines. */
    private void open(String supplierCode, String number) {
        int openedNow = ++opened;
        supplier = supplierCode;
        billNo = number;
        loading = true;
        printWhenLoaded = false;
        savesPayment = false;
        showBill(new JsonObject());
        phoneNote.setText("");
        payNote.setText(Texts.tr("Enter = ගෙවීම සුරැකී මුද්‍රණය වේ"));
        paying.clear();
        advanceAmount.clear();
        table.clearTicks();
        String query = query(supplierCode, number);
        session.run(() -> Json.child(session.request("GET", "/suppliers/known-bill?" + query, null).getObject(), "bill"), bill -> {
            if (openedNow == opened && loading && bill != null) {
                showBill(bill);
            }
        }, problem -> LOG.log(Level.FINE, "Not read ahead", problem));
        session.run(() -> Json.child(session.request("GET", "/suppliers/screen?summary=0&" + query, null).getObject(), "bill"), bill -> {
            if (openedNow == opened) {
                loading = false;
                if (bill.equals(shown)) {
                    showButtons(); // nothing changed: ticks and typed numbers stay
                } else {
                    showBill(bill);
                }
                if (printWhenLoaded) {
                    print();
                }
            }
        }, problem -> {
            if (openedNow == opened) {
                close();
                Ui.message(Ui.windowOf(this), problem.getMessage());
            }
        });
        requestFocus();
    }

    /** Shows the lines with the supplier's advance, loan, phone number and photo. */
    private void showBill(JsonObject bill) {
        shown = bill;
        JsonObject profile = Json.child(bill, "profile");
        lines = Json.objects(bill, "details");
        loan = Json.number(bill, "loan");
        advance = Json.number(profile, "advance_amount");
        phone.setText(Json.textOrEmpty(profile, "telephone_no"));
        picture.show(profile);
        showTotals();
    }

    private void showTotals() {
        boolean isOpen = supplier != null;
        title.setText(!isOpen ? "" : supplier + "   " + Texts.tr("බිල් අංකය:") + " " + (billNo == null ? Texts.tr("තවම මුද්‍රණය කර නැත") : billNo));
        Ui.setShown(phone, isOpen);
        phone.setDisable(billNo != null);
        printedList.setChosen(billNo == null ? null : supplier, billNo);
        unprintedList.setChosen(billNo == null ? supplier : null, null);
        table.show(lines);
        Ui.setShown(details, !lines.isEmpty());
        Ui.setShown(payRow, !lines.isEmpty());
        SupplierBill bill = bill(0);
        items.show(bill.getItemTotals());
        showTotalsRow(bill);
        billTotal.setText("Rs. " + Ui.money(bill.getSupplierTotal()));
        showButtons();
    }

    private void showButtons() {
        preview.setDisable(lines.isEmpty() || loading);
        print.setDisable(lines.isEmpty());
        boolean waits = loading && (lines.isEmpty() || printWhenLoaded);
        print.setText(Texts.tr(supplier == null ? "පළමුව බිලක් තෝරන්න" : waits ? "පූරණය වෙමින්..." : billNo == null ? "F4 බිල අවසන් කර මුද්‍රණය" : "F4 පිටපතක් මුද්‍රණය"));
    }

    private void showTotalsRow(SupplierBill bill) {
        totals.getChildren().setAll(Ui.label(Texts.tr("එකතුව"), "strong-text"), Ui.label(Texts.tr("අසුරුම්") + " " + bill.getPacks(), "strong-text"),
            Ui.label(Texts.tr("බර") + " " + Ui.weight(bill.getWeight()), "strong-text"),
            Ui.label(Texts.tr("ගනුදෙ එක") + " " + Ui.money(bill.getGross()), "strong-text"),
            Ui.label(Texts.tr("සැපයුම් එක") + " " + Ui.money(bill.getSupplierTotal()), "strong-text"),
            Ui.label(Texts.tr("කොමි") + " " + Ui.money(bill.getCommission()), "strong-text"), Ui.label(Texts.tr("අත්තිකාරම්") + " " + Ui.money(advance), "amber-text"));
    }

    private SupplierBill bill(double paid) {
        return new SupplierBill(supplier, lines, advance, paid, loan);
    }

    private void close() {
        opened++;
        supplier = null;
        billNo = null;
        loading = false;
        showBill(new JsonObject());
    }

    // ------------------------------------------------------------------ changes

    private void savePhone() {
        phoneNote.setText("…");
        session.run(() -> session.request("POST", "/suppliers/update-phone", Json.object("code", supplier, "telephone_no", phone.getText())),
            answer -> phoneNote.setText("✓ " + Texts.tr("සුරැකිණි")), problem -> phoneNote.setText(problem.getMessage()));
    }

    private void saveAdvance() {
        if (advanceAmount.getText().isEmpty()) {
            return;
        }
        int bill = opened;
        JsonObject body = Json.object("code", supplier, "advance_amount", advanceAmount.getText());
        session.run(() -> Json.child(session.request("POST", "/suppliers/advance", body).getObject(), "data"), saved -> {
            if (bill == opened) {
                advance = Json.number(saved, "advance_amount");
                advanceAmount.clear();
                showTotals();
            }
        }, problem -> Ui.message(Ui.windowOf(this), Texts.tr("යාවත්කාලීන කිරීම අසාර්ථක විය.") + "\n" + problem.getMessage()));
    }

    /** Right click: the ticked lines get another supplier and/or customer. */
    private void changeCodesOfTicked() {
        List<JsonObject> ticked = table.getTicked();
        CodesDialog dialog = new CodesDialog(Ui.windowOf(this), ticked);
        dialog.showAndWait().ifPresent(codes -> {
            JsonObject body = Json.merge(Json.object("transaction_ids", ticked.stream().map(Json::id).collect(Collectors.toList())), codes);
            session.save(() -> session.request("PUT", "/sales/bulk-update-supplier", body), answer -> open(supplier, billNo),
                problem -> Ui.message(Ui.windowOf(this), Texts.tr("යාවත්කාලීන කිරීම අසාර්ථක විය.") + "\n" + problem.getMessage()));
        });
    }

    // ------------------------------------------------------------------ printing

    private void shortcut(KeyEvent event) {
        if (event.getCode() == KeyCode.F4) {
            print();
        } else if (event.getCode() == KeyCode.F2) {
            showPreview();
        } else {
            return;
        }
        event.consume();
    }

    private void showPreview() {
        if (!lines.isEmpty() && !loading && new BillPreview(Ui.windowOf(this), layOut(bill(Json.number(paying.getText())), billNo), KeyCode.F4).showAndAsk()) {
            print();
        }
    }

    private Printout layOut(SupplierBill bill, String number) {
        String shownNumber = number == null ? "" : number;
        return isA4() ? SupplierA4Bill.layOut(bill, shownNumber, isBulk())
            : SupplierThermalBill.layOut(bill, shownNumber, isBulk(), isFourInch() ? SupplierThermalBill.WIDTH_4_INCH : SupplierThermalBill.WIDTH_3_INCH);
    }

    private void print() {
        print(Json.number(paying.getText()));
    }

    /** Prints the bill and saves what the supplier is paid now. */
    private void payAndPrint() {
        double amount = Json.number(paying.getText());
        if (amount <= 0) {
            payNote.setText(Texts.tr("මුදල ඇතුළත් කරන්න"));
            return;
        }
        savesPayment = true;
        print(amount);
    }

    /** Saves the payment for a bill that has its number now. Returns what went wrong, or null. */
    private String savePayment(JsonObject payment, String number) {
        try {
            payment.addProperty("bill_no", number);
            session.request("POST", "/supplier-loan", payment);
            return null;
        } catch (ApiException e) {
            LOG.log(Level.WARNING, "Payment not saved", e);
            return e.getMessage();
        }
    }

    private void print(double paid) {
        if (loading) {
            printWhenLoaded = true; // printed as soon as the server has confirmed the lines
            showButtons();
            return;
        }
        if (lines.isEmpty() || printing) {
            savesPayment = false;
            return;
        }
        printing = true;
        SupplierBill bill = bill(paid);
        // The server takes the payment off the total itself
        JsonObject payment = savesPayment ? Json.object("code", supplier, "loan_amount", paid, "total_amount", bill.getSupplierTotal(), "type", "Cash") : null;
        savesPayment = false;
        String number = billNo;
        JsonObject request = Json.object("transaction_ids", lines.stream().map(Json::id).collect(Collectors.toList()), "telephone_no", phone.getText(),
            "advance_amount", advance, "supplier_code", supplier);
        session.print(() -> {
            JsonObject answer = number == null ? finish(request) : Json.object("new_bill_no", number);
            if (payment != null) {
                answer.addProperty("payment_problem", savePayment(payment, Json.text(answer, "new_bill_no")));
            }
            return answer;
        }, answer -> {
            printing = false;
            String problem = Json.text(answer, "payment_problem");
            if (problem != null) {
                Ui.message(Ui.windowOf(this), Texts.tr("බිල සුරැකිණි, නමුත් ගෙවීම සුරැකුණේ නැත. එය \"සැපයුම්කරු ණය\" පිටුවේ ඇතුළත් කරන්න.") + "\n\n" + problem);
            }
            sendToPrinter(bill, Json.text(answer, "new_bill_no"));
            sendSms(request, number, Json.text(answer, "print_token"));
            summaryVersion = "";
            readAhead.remove(query(supplier, null)); // this supplier may get new lines
            close();
            refreshLists();
        }, problem -> {
            printing = false;
            Ui.message(Ui.windowOf(this), Texts.tr("බිල අවසන් කිරීමට නොහැකි විය:") + " " + problem.getMessage());
        });
    }

    /** Gives an unprinted bill its number. Sending it twice is safe: the server gives the same number again. */
    private JsonObject finish(JsonObject request) {
        JsonObject body = Json.merge(request.deepCopy(), Json.object("defer_sms", true));
        JsonObject answer = session.requestWithRetry("/suppliers/mark-as-printed", body, Session.FEW_TRIES);
        if (Json.textOrEmpty(answer, "new_bill_no").isEmpty()) {
            throw new ApiException(422, "No bill number was returned");
        }
        return answer;
    }

    private void sendToPrinter(SupplierBill bill, String number) {
        String problem = printer.print(layOut(bill, number), Ui.windowOf(this));
        if (problem != null) {
            Ui.message(Ui.windowOf(this), Texts.tr("බිල සුරැකිණි, නමුත් කඩදාසියේ මුද්‍රණය වුණේ නැත. මුද්‍රකය පරීක්ෂා කර, මුද්‍රණය කළ ලැයිස්තුවෙන් නැවත මුද්‍රණය කරන්න.")
                + "\n\n" + problem);
        }
    }

    /** The server sends the SMS and email copy. For a copy of an old bill only when there is a phone number. */
    private void sendSms(JsonObject request, String oldNumber, String printToken) {
        if (printToken != null) {
            runQuietly(() -> session.requestWithRetry("/suppliers/confirm-print", Json.object("print_token", printToken), Session.MANY_TRIES));
        } else if (oldNumber != null && !Json.textOrEmpty(request, "telephone_no").isEmpty()) {
            JsonObject body = Json.merge(request.deepCopy(), Json.object("bill_no", oldNumber, "is_reprint", true));
            runQuietly(() -> session.request("POST", "/suppliers/resend-sms", body).getObject());
        }
    }

    private void runQuietly(Supplier<JsonObject> work) {
        session.run(work, answer -> { }, problem -> LOG.log(Level.WARNING, "Supplier bill SMS / email request failed", problem));
    }
}
