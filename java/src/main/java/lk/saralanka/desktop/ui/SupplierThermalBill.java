package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Lays a supplier bill out for the receipt printer. */
final class SupplierThermalBill {

    static final double WIDTH_3_INCH = 350;
    static final double WIDTH_4_INCH = 384;

    private static final double MARGIN = 20;
    private static final double[] COLUMNS = {32, 21, 21, 26};
    private static final double TEXT = 18;
    private static final double LARGE = 28;

    private final ReceiptBlocks blocks;
    private final SupplierBill bill;
    private final List<Region> rows = new ArrayList<>();

    private SupplierThermalBill(SupplierBill bill, double width) {
        this.bill = bill;
        blocks = new ReceiptBlocks(width - MARGIN);
    }

    static Printout layOut(SupplierBill bill, String number, boolean combine, double width) {
        SupplierThermalBill layout = new SupplierThermalBill(bill, width);
        layout.addHead(number);
        layout.addLines(bill.getPrintedLines(combine));
        layout.addTotals();
        layout.addItems();
        return new Printout("Supplier bill " + number, width, layout.rows, false);
    }

    private static String fixed(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    private void addHead(String number) {
        rows.add(blocks.centred(blocks.bold(Shop.name(), 24)));
        HBox names = new HBox(15, ReceiptBlocks.framed(blocks.bold("F2-1", 22)), blocks.bold(Texts.tr("ගොවියා:"), TEXT),
            ReceiptBlocks.framed(blocks.bold(bill.getSupplier(), 22)));
        names.setAlignment(Pos.CENTER);
        names.setPadding(new Insets(12, 0, 12, 0));
        rows.add(names);
        rows.add(blocks.centred(blocks.bold(Texts.tr("විශේෂ ආර්ථික මධ්‍යස්ථානය දඹුල්ල"), 16)));
        rows.add(blocks.spread(10, blocks.bold(Texts.tr("දුර:") + " " + Shop.PHONE, 19), new Text()));
        rows.add(blocks.spread(3, blocks.text(Texts.tr("බිල් අංකය:") + " " + number, 17), blocks.text(Texts.tr("දිනය:") + " " + LocalDate.now(), 17)));
        rows.add(blocks.line(10, 10));
    }

    private void addLines(List<JsonObject> lines) {
        addRow(Texts.tr("වර්ගය"), Texts.tr("කේතය"), Texts.tr("මලු"), Texts.tr("කිලෝ"), Texts.tr("මිල"), Texts.tr("අගය"));
        rows.add(blocks.line(6, 4));
        for (JsonObject line : lines) {
            addRow(Json.textOrEmpty(line, "item_name"), Json.code(line, "customer_code"), String.valueOf(Json.integer(line, "packs")),
                Ui.shortNumber(Json.number(line, "weight")), Ui.shortNumber(Json.number(line, "price_per_kg")), Ui.shortNumber(SupplierBill.grossOf(line)));
        }
        rows.add(blocks.line(4, 6));
        rows.add(blocks.spread(0, blocks.bold(String.valueOf(bill.getPacks()), LARGE), blocks.bold(fixed(bill.getGross()), LARGE)));
    }

    /** Item and customer above; packs, weight, price and value below. */
    private void addRow(String item, String customer, String packs, String weight, String price, String value) {
        GridPane grid = blocks.grid(COLUMNS);
        grid.setPadding(new Insets(6, 0, 4, 0));
        ReceiptBlocks.add(grid, blocks.bold(item, TEXT), 0, 0, 3, HPos.LEFT);
        ReceiptBlocks.add(grid, blocks.bold(customer, TEXT), 2, 0, 2, HPos.RIGHT);
        ReceiptBlocks.add(grid, blocks.bold(packs, TEXT), 0, 1, 1, HPos.LEFT);
        ReceiptBlocks.add(grid, blocks.bold(weight, TEXT), 1, 1, 1, HPos.RIGHT);
        ReceiptBlocks.add(grid, blocks.bold(price, TEXT), 2, 1, 1, HPos.RIGHT);
        ReceiptBlocks.add(grid, blocks.bold(value, TEXT), 3, 1, 1, HPos.RIGHT);
        rows.add(grid);
    }

    private void addTotals() {
        addAmount(20, Texts.tr("මෙම බිලට මුළු අගය:"), fixed(bill.getGross()), LARGE);
        addAmount(4, Texts.tr("කොමිස් මුදල:"), "- " + fixed(bill.getCommission()), LARGE);
        if (bill.getPaid() > 0) {
            addAmount(8, Texts.tr("ගෙවූ මුදල (Paid):"), "- " + fixed(bill.getPaid()), TEXT);
            addAmount(4, Texts.tr("ඉතිරි මුදල (Remaining):"), fixed(bill.getSupplierTotal() - bill.getPaid()), TEXT);
            rows.add(blocks.line(5, 5));
        }
        addAmount(4, Texts.tr("අත්තිකාරම්"), "- " + fixed(bill.getAdvance()), TEXT);
        rows.add(blocks.line(6, 2));
        addAmount(0, Texts.tr("ශුද්ධ ඉතිරි ශේෂය:"), fixed(bill.getToPay()), LARGE);
        rows.add(blocks.line(2, 2));
        rows.add(blocks.line(0, 0));
        if (bill.getPreviousLoan() != 0) {
            addAmount(10, Texts.tr("පෙර ණය:"), "Rs. " + Ui.money(Math.abs(bill.getPreviousLoan())), 20);
        }
    }

    private void addAmount(double above, String title, String value, double size) {
        rows.add(blocks.spread(above, blocks.bold(title, 15), blocks.bold(value, size)));
    }

    /** Weight and packs of every item, two beside each other. */
    private void addItems() {
        rows.add(blocks.line(25, 10));
        List<JsonObject> items = bill.getItemTotals();
        for (int i = 0; i < items.size(); i += 2) {
            Text second = i + 1 < items.size() ? itemTotal(items.get(i + 1)) : new Text();
            rows.add(blocks.spread(6, itemTotal(items.get(i)), second));
        }
    }

    private Text itemTotal(JsonObject item) {
        return blocks.bold(Json.textOrEmpty(item, "item_name") + ": " + Ui.shortNumber(Json.number(item, "weight")) + "/" + Json.integer(item, "packs"), 14);
    }
}
