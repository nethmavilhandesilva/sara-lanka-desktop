package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.util.Duration;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.data.Json;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * What an Admin sees instead of the billing screen: the customers' bills at the sides, the suppliers' bills in the middle.
 * A click prints a copy on the receipt printer. Nothing is changed in the records.
 */
class AdminView extends HBox implements Screen {

    private static final Logger LOG = Logger.getLogger(AdminView.class.getName());
    private static final Duration REFRESH_EVERY = Duration.seconds(4);

    private final Session session;
    private final BillPrinter printer;
    private final SalesModel model;
    private final BillList printedCustomers = new BillList(true, this::printCustomerBill);
    private final BillList unprintedCustomers = new BillList(false, this::printCustomerBill);
    private final SupplierList printedSuppliers = new SupplierList(true, "මුද්‍රණය කළ ගොවීන්", this::showSupplierBill);
    private final SupplierList unprintedSuppliers = new SupplierList(false, "මුද්‍රණය නොකළ ගොවීන්", this::showSupplierBill);
    private final Timeline refresh = new Timeline(new KeyFrame(REFRESH_EVERY, event -> refresh()));

    AdminView(Session session, Settings settings) {
        this.session = session;
        printer = new BillPrinter(settings);
        model = new SalesModel(session, this::showCustomers);
        HBox suppliers = new HBox(printedSuppliers, unprintedSuppliers);
        suppliers.getStyleClass().add("admin-lists");
        HBox.setHgrow(suppliers, Priority.ALWAYS);
        getStyleClass().add("billing");
        getChildren().addAll(printedCustomers, suppliers, unprintedCustomers);
    }

    @Override
    public void start() {
        refresh();
        refresh.setCycleCount(Animation.INDEFINITE);
        refresh.play();
    }

    @Override
    public void stop() {
        refresh.stop();
    }

    private void refresh() {
        model.refresh();
        session.run(() -> Json.child(session.request("GET", "/suppliers/screen", null).getObject(), "summary"), summary -> {
            printedSuppliers.update(Json.objects(summary, "printed"));
            unprintedSuppliers.update(Json.objects(summary, "unprinted"));
        }, problem -> LOG.log(Level.FINE, "Suppliers not refreshed", problem));
    }

    private void showCustomers() {
        printedCustomers.update(model.getSales(), model.getPrinting(), null);
        unprintedCustomers.update(model.getSales(), model.getPrinting(), null);
    }

    private void printCustomerBill(BillList.Entry entry) {
        Bill bill = new Bill(entry.getBillNo() == null ? "N/A" : entry.getBillNo(), entry.getCustomer(), 0, entry.getSales(), false);
        print(new Printout("Bill " + bill.getNumber(), ThermalBill.WIDTH, ThermalBill.layOut(bill), false));
    }

    /** Shows the supplier's bill first; it is printed from that window. */
    private void showSupplierBill(JsonObject entry) {
        String supplier = Json.textOrEmpty(entry, "supplier_code");
        String number = Json.textOrEmpty(entry, "supplier_bill_no");
        String address = "/suppliers/screen?summary=0&supplier=" + encode(supplier) + (number.isEmpty() ? "" : "&bill=" + encode(number));
        session.run(() -> Json.child(session.request("GET", address, null).getObject(), "bill"), record -> {
            SupplierBill bill = new SupplierBill(supplier, Json.objects(record, "details"), Json.number(Json.child(record, "profile"), "advance_amount"), 0,
                Json.number(record, "loan"));
            Printout paper = SupplierThermalBill.layOut(bill, number, false, SupplierThermalBill.WIDTH_3_INCH);
            if (!bill.getLines().isEmpty() && new BillPreview(getScene().getWindow(), paper, KeyCode.F4).showAndAsk()) {
                print(SupplierThermalBill.layOut(bill, number, false, SupplierThermalBill.WIDTH_3_INCH));
            }
        }, problem -> Ui.message(getScene().getWindow(), problem.getMessage()));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private void print(Printout paper) {
        String problem = printer.print(paper, getScene().getWindow());
        if (problem != null) {
            Ui.message(getScene().getWindow(), problem);
        }
    }
}
