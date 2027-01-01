package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.ApiException;
import lk.saralanka.desktop.data.Json;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Payments for printed supplier bills: bills without a payment on the left, bills with one on the right. F4 saves the
 * payment and prints a copy of the bill with it. Everything is in the hosted database only.
 */
class SupplierLoansView extends HBox implements Screen {

    private static final Logger LOG = Logger.getLogger(SupplierLoansView.class.getName());
    private static final double PICTURE_SIZE = 60;

    private final Session session;
    private final BillPrinter printer;
    private final SupplierList openBills = new SupplierList(true, "මුද්‍රණය කළ", this::open);
    private final SupplierList paidBills = new SupplierList(false, "ණය ලබාගත්", this::open);
    private final Label title = Ui.label("", "screen-title");
    private final Label note = Ui.label("", "yellow-text");
    private final Label payment = Ui.label("", "green-text");
    private final PersonPicture picture;
    private final RecordTable table = new RecordTable();
    private final RecordTable items = new RecordTable();
    private final Button pay = Ui.button("Print Copy (F4)", this::pay, "print-button");

    private String supplier;
    private String billNo;
    private List<JsonObject> lines = List.of();
    private JsonObject profile;
    /** Grows when another bill is opened; an answer for an earlier bill is then ignored. */
    private int opened;

    /**
     * @param showFarmerReport   opens the report of one supplier
     * @param showPaymentsReport opens the list of all payments
     */
    SupplierLoansView(Session session, Settings settings, Runnable showFarmerReport, Runnable showPaymentsReport) {
        this.session = session;
        printer = new BillPrinter(settings);
        picture = new PersonPicture(session, "suppliers/profiles", PICTURE_SIZE);
        buildTables();
        paidBills.setWhenRightClicked(this::deletePayment);
        HBox head = new HBox(12, Ui.label(Texts.tr("සැපයුම්කරු ණය"), "screen-title"), Ui.spacer(),
            Ui.button(Texts.tr("📊 ගොවි වාර්තාව").replace("📊 ", ""), showFarmerReport, "other-button"),
            Ui.button(Texts.tr("ගොවි ණය වාර්තාව"), showPaymentsReport, "other-button"));
        HBox bill = new HBox(14, title, note, Ui.spacer(), picture);
        head.setAlignment(Pos.CENTER_LEFT);
        bill.setAlignment(Pos.CENTER_LEFT);
        pay.setMaxWidth(Double.MAX_VALUE);
        VBox page = new VBox(14, head, bill, table, items, payment, pay, Ui.label(Texts.tr("ණය ලබාගත්") + ": right click = delete", "white-text"));
        page.getStyleClass().add("bill-form");
        ScrollPane middle = new ScrollPane(page);
        middle.setFitToWidth(true);
        middle.getStyleClass().addAll("bill-page", "supplier-page");
        HBox.setHgrow(middle, Priority.ALWAYS);
        getStyleClass().add("billing");
        getChildren().addAll(openBills, middle, paidBills);
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.F4) {
                pay();
                event.consume();
            }
        });
        close();
    }

    private void buildTables() {
        table.addColumn(Texts.tr("බිල් අං:"), 70, "bill_no");
        table.addColumn(Texts.tr("ගනුදෙ"), 80, "customer_code");
        table.addColumn(Texts.tr("අයිත"), 120, "item_name");
        table.addColumn(Texts.tr("අසුරුම්"), 60, "packs");
        table.addColumn(Texts.tr("බර"), 80, "weight");
        table.addColumn(Texts.tr("ගනුදෙ මිල"), 80, "price_per_kg");
        table.addColumn(Texts.tr("සැපයුම් මිල"), 80, "SupplierPricePerKg");
        table.addColumn(Texts.tr("ගනුදෙ එක"), 100, line -> Ui.money(SupplierBill.grossOf(line)));
        table.addColumn(Texts.tr("සැපයුම් එක"), 100, line -> Ui.money(Json.number(line, "SupplierTotal")));
        table.addColumn(Texts.tr("කොමි"), 80, line -> Ui.money(SupplierBill.commissionOf(line)));
        table.setWhenClicked(this::changeCodes);
        items.addColumn(Texts.tr("අයිතමය නම"), 200, "item_name");
        items.addColumn(Texts.tr("බර(kg)"), 120, item -> Ui.shortNumber(Json.number(item, "weight")));
        items.addColumn(Texts.tr("මලු"), 100, item -> String.valueOf(Json.integer(item, "packs")));
    }

    // ------------------------------------------------------------------ data

    @Override
    public void start() {
        session.run(() -> Json.objects(session.request("GET", "/suppliers/supplierloans", null).getObject(), "printed"), openBills::update, this::failed);
        session.run(() -> Json.objects(session.request("GET", "/suppliers/loan-summary", null).getObject(), "data"), paidBills::update, this::failed);
    }

    private void failed(RuntimeException problem) {
        LOG.log(Level.WARNING, "Supplier loans", problem);
        note.setText(problem.getMessage());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private void open(JsonObject bill) {
        open(Json.textOrEmpty(bill, "supplier_code"), Json.textOrEmpty(bill, "supplier_bill_no"));
    }

    private void open(String code, String number) {
        close();
        int openedNow = opened;
        supplier = code;
        billNo = number;
        title.setText(code + "   " + Texts.tr("බිල් අංකය:") + " " + number);
        session.run(() -> read(code, number), bill -> {
            if (openedNow == opened) {
                showBill(bill);
            }
        }, this::failed);
        requestFocus();
    }

    /** Lines, profile and payment of one bill. Waits for the server. */
    private JsonObject read(String code, String number) {
        List<JsonObject> details = Json.objects(session.request("GET", "/suppliers/bill/" + encode(number) + "/details", null).getArray()).stream()
            .filter(line -> Json.code(line, "supplier_code").equals(Json.code(code))).collect(Collectors.toList());
        return Json.object("lines", details, "profile", readOrNull("/suppliers/search-by-code/" + encode(code)),
            "payment", readOrNull("/supplier-loan/search?code=" + encode(code) + "&bill_no=" + encode(number)));
    }

    /** The record, or null when the server does not have it. */
    private JsonObject readOrNull(String address) {
        try {
            return session.request("GET", address, null).getObject();
        } catch (ApiException e) {
            if (e.getStatus() == 404) {
                return null;
            }
            throw e;
        }
    }

    private void showBill(JsonObject bill) {
        lines = Json.objects(bill, "lines");
        profile = Json.child(bill, "profile");
        picture.show(profile);
        JsonObject paid = Json.child(bill, "payment");
        payment.setText(paid == null ? "" : Texts.tr("ගෙවූ මුදල (Paid Amount)") + ": " + Ui.money(Json.number(paid, "loan_amount")) + "     "
            + Texts.tr("මුළු ශේෂය (Remaining Balance)") + ": " + Ui.money(Json.number(paid, "total_amount"))
            + ("Cheque".equals(Json.text(paid, "type")) ? "     " + SupplierPaymentsReport.detailsOf(paid) : ""));
        table.show(lines);
        SupplierBill content = bill(0);
        items.show(content.getItemTotals());
        Ui.setShown(items, !lines.isEmpty());
        note.setText(lines.isEmpty() ? "" : Texts.tr("ගෙවිය යුතු: රු.") + " " + Ui.money(content.getSupplierTotal()));
        pay.setDisable(lines.isEmpty());
    }

    private SupplierBill bill(double paid) {
        return new SupplierBill(supplier, lines, Json.number(profile, "advance_amount"), paid, 0);
    }

    private void close() {
        opened++;
        supplier = null;
        billNo = null;
        title.setText("");
        showBill(new JsonObject());
    }

    // ------------------------------------------------------------------ changes

    /** A click on a line changes its supplier or customer. */
    private void changeCodes(JsonObject line) {
        new CodesDialog(getScene().getWindow(), List.of(line)).showAndWait().ifPresent(codes -> {
            JsonObject body = Json.merge(Json.object("supplier_code", Json.text(line, "supplier_code"), "customer_code", Json.text(line, "customer_code")), codes);
            session.save(() -> session.request("PUT", "/sales/" + Json.id(line) + "/update-supplier", body), answer -> {
                open(supplier, billNo);
                start();
            }, this::failed);
        });
    }

    private void deletePayment(JsonObject bill) {
        String code = Json.textOrEmpty(bill, "supplier_code");
        String number = Json.text(bill, "supplier_bill_no");
        String question = code + "  " + Texts.tr("බිල් අංකය:") + " " + number + "\n" + Texts.tr("මකා දැමීමට ඔබට විශ්වාසද?");
        if (Ui.confirm(getScene().getWindow(), question)) {
            session.save(() -> session.request("POST", "/suppliers/delete-loan-record", Json.object("code", code, "bill_no", number)), answer -> {
                close();
                start();
            }, this::failed);
        }
    }

    /** Saves the payment, then prints a copy of the bill with it. */
    private void pay() {
        if (lines.isEmpty()) {
            return;
        }
        SupplierBill unpaid = bill(0);
        new PaymentDialog(getScene().getWindow(), unpaid.getSupplierTotal()).showAndWait().ifPresent(details -> {
            SupplierBill paid = bill(Json.number(details, "loan_amount"));
            List<Long> ids = lines.stream().map(Json::id).collect(Collectors.toList());
            JsonObject body = Json.merge(Json.object("code", supplier, "bill_no", billNo, "total_amount", unpaid.getSupplierTotal(), "transaction_ids", ids), details);
            JsonObject sms = Json.object("bill_no", billNo, "telephone_no", Json.textOrEmpty(profile, "telephone_no"), "supplier_code", supplier,
                "transaction_ids", ids, "advance_amount", paid.getAdvance(), "is_reprint", true);
            pay.setDisable(true);
            session.save(() -> session.request("POST", "/supplier-loan", body), answer -> {
                print(paid, Json.text(body, "bill_no"));
                sendSms(sms);
                close();
                start();
            }, problem -> {
                pay.setDisable(false);
                Ui.message(getScene().getWindow(), Texts.tr("දත්ත සුරැකීම අසාර්ථක විය.") + "\n" + problem.getMessage());
            });
        });
    }

    private void print(SupplierBill bill, String number) {
        String problem = printer.print(SupplierThermalBill.layOut(bill, number, false, SupplierThermalBill.WIDTH_3_INCH), getScene().getWindow());
        if (problem != null) {
            Ui.message(getScene().getWindow(), problem);
        }
    }

    private void sendSms(JsonObject sms) {
        if (!Json.textOrEmpty(sms, "telephone_no").isEmpty()) {
            session.run(() -> session.request("POST", "/suppliers/resend-sms", sms), answer -> { }, problem -> LOG.log(Level.WARNING, "SMS not sent", problem));
        }
    }
}
