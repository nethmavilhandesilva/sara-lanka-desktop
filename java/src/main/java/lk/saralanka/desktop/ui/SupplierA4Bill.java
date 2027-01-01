package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.ArrayList;
import java.util.List;

/** Lays a supplier bill out for the "A4" printer setting. */
final class SupplierA4Bill {

    private static final int NAME_COLUMN = 0;
    private static final double TOP_MARGIN = 20 * A4Blocks.MM;

    private final A4Blocks blocks = new A4Blocks();
    private final SupplierBill bill;
    private final List<JsonObject> lines;
    private final String number;

    private SupplierA4Bill(SupplierBill bill, String number, boolean combine) {
        this.bill = bill;
        this.number = number;
        lines = bill.getPrintedLines(combine);
    }

    static Printout layOut(SupplierBill bill, String number, boolean combine) {
        SupplierA4Bill layout = new SupplierA4Bill(bill, number, combine);
        int count = A4Blocks.pageCount(layout.lines.size());
        List<Region> pages = new ArrayList<>();
        for (int page = 1; page <= count; page++) {
            pages.add(layout.page(page, count));
        }
        return new Printout("Supplier bill " + number, A4Blocks.WIDTH, pages, true);
    }

    private Region page(int page, int count) {
        VBox box = A4Blocks.page();
        if (page == 1) {
            box.setPadding(new Insets(TOP_MARGIN, 0, 0, 0));
            box.getChildren().addAll(blocks.shop(), blocks.framed(A4Blocks.NORMAL, Texts.tr("ගොවියා:") + " " + bill.getSupplier(),
                Texts.tr("අං:") + " " + number, Texts.tr("දිනය:") + " " + blocks.date(), blocks.time()));
        }
        if (count > 1) {
            box.getChildren().add(blocks.pageNumber(page, count));
        }
        int from = (page - 1) * A4Blocks.LINES_PER_PAGE;
        box.getChildren().add(table(lines.subList(from, Math.min(from + A4Blocks.LINES_PER_PAGE, lines.size()))));
        if (page == count) {
            box.getChildren().addAll(totals(), blocks.thanks());
        } else {
            box.getChildren().add(blocks.turnOver());
        }
        return box;
    }

    private Region table(List<JsonObject> pageLines) {
        GridPane table = A4Blocks.table(30, 10, 15, 15, 15, 15);
        blocks.addRow(table, A4Blocks.SMALL, NAME_COLUMN, Pos.CENTER_RIGHT, Texts.tr("වර්ගය"), Texts.tr("මලු"), Texts.tr("බර"), Texts.tr("මිල"),
            Texts.tr("ගනු"), Texts.tr("එකතුව"));
        for (JsonObject line : pageLines) {
            blocks.addRow(table, A4Blocks.NORMAL, NAME_COLUMN, Pos.CENTER_RIGHT, Json.textOrEmpty(line, "item_name"),
                String.valueOf(Json.integer(line, "packs")), Ui.shortNumber(Json.number(line, "weight")), Ui.shortNumber(Json.number(line, "price_per_kg")),
                Json.code(line, "customer_code"), Ui.shortNumber(SupplierBill.grossOf(line)));
        }
        blocks.addRow(table, A4Blocks.SMALL, NAME_COLUMN, Pos.CENTER_RIGHT, Texts.tr("මෙම පිටුවේ එකතුව"), "", "", "",
            String.valueOf(pageLines.stream().mapToInt(line -> Json.integer(line, "packs")).sum()),
            Ui.shortNumber(pageLines.stream().mapToDouble(SupplierBill::grossOf).sum()));
        return table;
    }

    private Region totals() {
        String rupees = Texts.tr("රු.") + " ";
        VBox totals = new VBox(1.3 * A4Blocks.MM,
            blocks.amount(Texts.tr("මුළු එකතුව:"), rupees + Ui.shortNumber(bill.getGross()), A4Blocks.NORMAL),
            blocks.amount(Texts.tr("කොමිස් මුදල:"), rupees + "-" + Ui.shortNumber(bill.getCommission()), A4Blocks.NORMAL),
            blocks.amount(Texts.tr("අත්තිකාරම්:"), rupees + "-" + Ui.shortNumber(bill.getAdvance()), A4Blocks.NORMAL));
        if (bill.getPaid() > 0) {
            totals.getChildren().add(blocks.amount(Texts.tr("ගෙවූ මුදල:"), rupees + "-" + Ui.shortNumber(bill.getPaid()), A4Blocks.NORMAL));
        }
        totals.getChildren().add(blocks.toPay(Texts.tr("ගෙවිය යුතු මුදල:"), rupees + Ui.shortNumber(bill.getToPay())));
        if (bill.getPreviousLoan() != 0) {
            totals.getChildren().add(blocks.amount(Texts.tr("පෙර ණය:"), rupees + Ui.money(Math.abs(bill.getPreviousLoan())), A4Blocks.NORMAL));
        }
        return totals;
    }
}
