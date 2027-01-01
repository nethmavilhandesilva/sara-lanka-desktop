package lk.saralanka.desktop.ui;

import javafx.geometry.Pos;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Texts;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Lays a customer bill out for the "A4" printer setting. */
final class A4Bill {

    private static final int NAME_COLUMN = 1;

    private final A4Blocks blocks = new A4Blocks();
    private final Bill bill;

    private A4Bill(Bill bill) {
        this.bill = bill;
    }

    /** Returns the pages of the bill. */
    static List<Region> layOut(Bill bill) {
        A4Bill layout = new A4Bill(bill);
        int count = A4Blocks.pageCount(bill.getLines().size());
        List<Region> pages = new ArrayList<>();
        for (int number = 1; number <= count; number++) {
            pages.add(layout.page(number, count));
        }
        return pages;
    }

    private Region page(int number, int count) {
        VBox page = A4Blocks.page();
        if (number == 1) {
            page.getChildren().addAll(blocks.shop(),
                blocks.framed(A4Blocks.TITLE, "F2-1", Texts.tr("ගණුම්කරු:") + " " + bill.getCustomer().toUpperCase(Locale.ROOT)),
                blocks.framed(A4Blocks.LARGE, Texts.tr("අංකය:") + " " + bill.getNumber(), Texts.tr("දිනය:") + " " + blocks.date()));
        }
        if (count > 1) {
            page.getChildren().add(blocks.pageNumber(number, count));
        }
        int from = (number - 1) * A4Blocks.LINES_PER_PAGE;
        page.getChildren().add(table(bill.getLines().subList(from, Math.min(from + A4Blocks.LINES_PER_PAGE, bill.getLines().size())), from));
        if (number == count) {
            page.getChildren().addAll(totals(), blocks.thanks());
        } else {
            page.getChildren().add(blocks.turnOver());
        }
        return page;
    }

    private Region table(List<Bill.Line> lines, int from) {
        GridPane table = A4Blocks.table(8, 32, 15, 15, 10, 20);
        blocks.addRow(table, A4Blocks.SMALL, NAME_COLUMN, Pos.CENTER, "#", Texts.tr("අයිතමය"), Texts.tr("බර(kg)"), Texts.tr("මිල"), Texts.tr("මලු"), Texts.tr("එකතුව"));
        int number = from;
        for (Bill.Line line : lines) {
            number++;
            blocks.addRow(table, A4Blocks.LARGE, NAME_COLUMN, Pos.CENTER_RIGHT, String.valueOf(number), line.getItemName() + "\n" + line.getItemCode(),
                Ui.money(line.getWeight()), Ui.money(line.getPrice()), String.valueOf(line.getPacks()), Ui.money(line.getTotal()));
        }
        blocks.addRow(table, A4Blocks.SMALL, NAME_COLUMN, Pos.CENTER_RIGHT, "", Texts.tr("මෙම පිටුවේ එකතුව"),
            Ui.money(lines.stream().mapToDouble(Bill.Line::getWeight).sum()), "", String.valueOf(lines.stream().mapToInt(Bill.Line::getPacks).sum()),
            Ui.money(lines.stream().mapToDouble(Bill.Line::getTotal).sum()));
        return table;
    }

    private Region totals() {
        String rupees = Texts.tr("රු.") + " ";
        VBox totals = new VBox(1.3 * A4Blocks.MM, blocks.amount(Texts.tr("භාණ්ඩ එකතුව:"), rupees + Ui.money(bill.getTotal()), A4Blocks.NORMAL));
        if (bill.getPreviousLoan() != 0) {
            totals.getChildren().add(blocks.amount(Texts.tr("පෙර ණය:"), rupees + Ui.money(Math.abs(bill.getPreviousLoan())), A4Blocks.NORMAL));
        }
        totals.getChildren().add(blocks.toPay(Texts.tr("මුළු ගෙවිය යුතු මුදල:"), rupees + Ui.money(bill.getTotal() + bill.getPreviousLoan())));
        return totals;
    }
}
