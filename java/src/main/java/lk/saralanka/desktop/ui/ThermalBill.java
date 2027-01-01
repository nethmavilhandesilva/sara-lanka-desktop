package lk.saralanka.desktop.ui;

import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Lays a bill out for the 80 mm receipt printer. The result is a list of rows, so a long bill can go on several pages. */
public final class ThermalBill {

    /** Width in pixels of 1/96 inch: 74 mm, so nothing is cut off on 80 mm paper. */
    public static final double WIDTH = 280;

    private static final double INNER = WIDTH - 12;
    private static final double[] COLUMNS = {16, 24, 26, 34};

    private final ReceiptBlocks blocks = new ReceiptBlocks(INNER);

    private ThermalBill() {
    }

    public static List<Region> layOut(Bill bill) {
        return new ThermalBill().rows(bill);
    }

    private List<Region> rows(Bill bill) {
        LocalDateTime now = LocalDateTime.now();
        List<Region> rows = new ArrayList<>();
        rows.add(header());
        rows.add(blocks.centred(blocks.bold(Texts.tr(Shop.BILL_ADDRESS), 10)));
        rows.add(blocks.spread(8, blocks.text(Texts.tr("වේලාව") + " : " + now.format(DateTimeFormatter.ofPattern("hh:mm:ss a", Locale.US)), 13),
            blocks.text(Texts.tr("දිනය") + " : " + now.format(DateTimeFormatter.ofPattern("MM/dd/yyyy")), 13)));
        rows.add(blocks.spread(0, blocks.text(Texts.tr("දු.ඇ") + " :" + Shop.BILL_PHONES, 12), new Text()));
        rows.add(numberAndCustomer(bill));
        rows.add(blocks.line(8, 6));
        rows.add(columnTitles());
        rows.add(blocks.line(6, 6));
        bill.getLines().forEach(line -> rows.add(billLine(line)));
        rows.add(blocks.line(0, 2));
        rows.add(blocks.spread(0, blocks.text("  " + packs(bill.getPacks()), 14), blocks.text(String.format(Locale.US, "%.2f", bill.getTotal()), 14)));
        rows.add(blocks.line(6, 6));
        rows.add(blocks.spread(0, blocks.text(" " + Texts.tr("එකතුව"), 15), blocks.bold(Ui.money(bill.getTotal()), 28)));
        rows.add(blocks.line(4, 3));
        rows.add(blocks.line(0, 0));
        if (bill.getPreviousLoan() != 0) {
            rows.add(blocks.spread(8, blocks.text(Texts.tr("පෙර ණය:"), 15), blocks.text("Rs. " + Ui.money(Math.abs(bill.getPreviousLoan())), 15)));
        }
        rows.add(footer());
        return rows;
    }

    private Region header() {
        HBox badge = ReceiptBlocks.framed(blocks.bold(Shop.BILL_BADGE, 20));
        HBox name = new HBox(blocks.bold(Shop.name(), 26));
        name.setAlignment(Pos.CENTER);
        HBox.setHgrow(name, Priority.ALWAYS);
        HBox header = new HBox(10, badge, name);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPrefWidth(INNER);
        return header;
    }

    private Region numberAndCustomer(Bill bill) {
        HBox customer = new HBox(blocks.bold(bill.getCustomer().toUpperCase(Locale.ROOT), 26));
        customer.setAlignment(Pos.CENTER);
        customer.setMinWidth(INNER * 0.48);
        customer.setStyle("-fx-border-color: black; -fx-padding: 2 8 2 8;");
        HBox box = new HBox(blocks.text(Texts.tr("බිල් අංකය") + " : " + bill.getNumber(), 13), Ui.spacer(), customer);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new Insets(6, 0, 0, 0));
        box.setPrefWidth(INNER);
        return box;
    }

    private Region columnTitles() {
        GridPane grid = blocks.grid(COLUMNS);
        ReceiptBlocks.add(grid, blocks.text(Texts.tr("වර්ගය"), 14), 0, 0, 2, HPos.LEFT);
        ReceiptBlocks.add(grid, blocks.text(Texts.tr("අයිතිය"), 14), 2, 0, 2, HPos.RIGHT);
        ReceiptBlocks.add(grid, blocks.text(Texts.tr("මලු"), 14), 0, 1, 1, HPos.LEFT);
        ReceiptBlocks.add(grid, blocks.text(Texts.tr("බර"), 14), 1, 1, 1, HPos.LEFT);
        ReceiptBlocks.add(grid, blocks.text(Texts.tr("මිල"), 14), 2, 1, 1, HPos.CENTER);
        ReceiptBlocks.add(grid, blocks.text(Texts.tr("එකතුව"), 14), 3, 1, 1, HPos.CENTER);
        return grid;
    }

    /** Item and owner (supplier) above; packs, weight, price and value below. */
    private Region billLine(Bill.Line line) {
        GridPane grid = blocks.grid(COLUMNS);
        grid.setPadding(new Insets(4, 0, 1, 0));
        ReceiptBlocks.add(grid, blocks.text(line.getItemName(), 14), 0, 0, 3, HPos.LEFT);
        ReceiptBlocks.add(grid, blocks.text(line.getSupplier(), 14), 2, 0, 2, HPos.RIGHT);
        ReceiptBlocks.add(grid, blocks.text(packs(line.getPacks()), 14), 0, 1, 1, HPos.CENTER);
        ReceiptBlocks.add(grid, blocks.text(Ui.money(line.getWeight()), 14), 1, 1, 1, HPos.RIGHT);
        ReceiptBlocks.add(grid, blocks.text(Ui.money(line.getPrice()), 14), 2, 1, 1, HPos.RIGHT);
        ReceiptBlocks.add(grid, blocks.text(Ui.money(line.getTotal()), 14), 3, 1, 1, HPos.RIGHT);
        return grid;
    }

    private static String packs(int value) {
        return new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US)).format(value);
    }

    private Region footer() {
        VBox footer = new VBox(2);
        footer.setAlignment(Pos.CENTER);
        footer.setPadding(new Insets(50, 0, 6, 0));
        footer.setPrefWidth(INNER);
        Shop.BILL_FOOTER.forEach(line -> footer.getChildren().add(blocks.bold(Texts.tr(line), 11)));
        return footer;
    }
}
