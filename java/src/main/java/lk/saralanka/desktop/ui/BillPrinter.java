package lk.saralanka.desktop.ui;

import javafx.geometry.Insets;
import javafx.print.PageLayout;
import javafx.print.PageOrientation;
import javafx.print.Paper;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.transform.Scale;
import javafx.stage.Window;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;

import java.util.ArrayList;
import java.util.List;

/** Prints bills: straight to the chosen printer, or with the print window of the system. */
class BillPrinter {

    static final String PAPER_A4 = "a4";
    static final String PAPER_THERMAL = "thermal";
    static final String MODE_DIALOG = "dialog";
    static final String MODE_DIRECT = "direct";

    /** Paper sizes are in points (1/72 inch), screens in pixels (1/96 inch). */
    private static final double POINTS_PER_PIXEL = 72.0 / 96.0;

    /** White space beside the bill, so its last letters are not cut off. */
    private static final double SIDE_MARGIN = 6;

    private static boolean toldNoPrinter;

    private final Settings settings;

    BillPrinter(Settings settings) {
        this.settings = settings;
    }

    /** Lays a customer bill out for the paper that is chosen in the top bar. */
    Printout layOut(Bill bill) {
        boolean isA4 = PAPER_A4.equals(settings.get(Settings.PAPER, PAPER_THERMAL));
        String name = "Bill " + bill.getNumber();
        return isA4 ? new Printout(name, A4Blocks.WIDTH, A4Bill.layOut(bill), true) : new Printout(name, ThermalBill.WIDTH, ThermalBill.layOut(bill), false);
    }

    /**
     * Prints a bill. Must run on the JavaFX thread.
     *
     * @return what went wrong, or null
     */
    String print(Printout bill, Window owner) {
        return print(bill, owner, MODE_DIALOG.equals(settings.get(Settings.PRINT_MODE, MODE_DIRECT)));
    }

    /**
     * Prints a bill that is already saved. A problem is only shown as a small note, so the cashier can go on at once; on a computer
     * without any printer only the first time.
     */
    void printSaved(Printout bill, Window owner) {
        String problem = print(bill, owner);
        if (problem == null) {
            return;
        }
        boolean hasPrinter = !Printer.getAllPrinters().isEmpty();
        if (hasPrinter || !toldNoPrinter) {
            Ui.note(owner, Texts.tr("බිල සුරැකිණි, නමුත් කඩදාසියේ මුද්‍රණය වුණේ නැත. මුද්‍රකය පරීක්ෂා කර, මුද්‍රණය කළ ලැයිස්තුවෙන් නැවත මුද්‍රණය කරන්න.") + "\n" + problem);
        }
        toldNoPrinter = !hasPrinter;
    }

    /** The same, but the print window of the system is always shown first. */
    String printWithWindow(Printout paper, Window owner) {
        return print(paper, owner, true);
    }

    private String print(Printout bill, Window owner, boolean showsWindow) {
        Printer printer = chosenPrinter();
        String chosenName = settings.get(Settings.PRINTER, "");
        if (printer == null) {
            return chosenName.isEmpty() ? Texts.tr("මෙම පරිගණකයේ මුද්‍රකයක් ස්ථාපනය කර නැත.") : Texts.tr("තෝරාගත් මුද්‍රකය හමු නොවීය:") + " " + chosenName;
        }
        PrinterJob job = PrinterJob.createPrinterJob(printer);
        if (job == null) {
            return Texts.tr("මෙම මුද්‍රකය භාවිතා කළ නොහැක:") + " " + printer.getName();
        }
        job.getJobSettings().setJobName(bill.getName());
        job.getJobSettings().setPageLayout(pageLayout(printer));
        if (showsWindow && !job.showPrintDialog(owner)) {
            job.cancelJob();
            return null; // the cashier closed the print window
        }
        for (Region page : pages(bill, job.getJobSettings().getPageLayout())) {
            if (!job.printPage(page)) {
                job.cancelJob();
                return Texts.tr("මුද්‍රකය බිල භාර ගත්තේ නැත:") + " " + job.getPrinter().getName();
            }
        }
        return job.endJob() ? null : Texts.tr("බිල මුද්‍රකයට යැවීමට නොහැකි විය.");
    }

    private Printer chosenPrinter() {
        String name = settings.get(Settings.PRINTER, "");
        return name.isEmpty() ? Printer.getDefaultPrinter()
            : Printer.getAllPrinters().stream().filter(printer -> printer.getName().equals(name)).findFirst().orElse(null);
    }

    /** The printer's own paper, without margins where the printer allows it. */
    private static PageLayout pageLayout(Printer printer) {
        Paper paper = printer.getPrinterAttributes().getDefaultPaper();
        return printer.createPageLayout(paper, PageOrientation.PORTRAIT, Printer.MarginType.HARDWARE_MINIMUM);
    }

    /** Puts the parts on as many pages as the paper needs. A row is never cut in two. */
    private static List<Region> pages(Printout bill, PageLayout layout) {
        double billWidth = bill.getWidth();
        double scale = Math.min(POINTS_PER_PIXEL, layout.getPrintableWidth() / billWidth);
        double pageHeight = layout.getPrintableHeight() / scale;
        measure(bill.getParts());
        List<Region> pages = new ArrayList<>();
        VBox page = null;
        double used = 0;
        for (Region part : bill.getParts()) {
            double height = part.getHeight();
            if (page == null || bill.isPartPerPage() || used + height > pageHeight) {
                page = new VBox();
                page.setPadding(new Insets(0, SIDE_MARGIN, 0, SIDE_MARGIN));
                page.getTransforms().add(new Scale(scale, scale));
                page.setTranslateX(Math.max(0, (layout.getPrintableWidth() - billWidth * scale) / 2));
                pages.add(page);
                used = 0;
            }
            page.getChildren().add(part);
            used += height;
        }
        return pages;
    }

    /** Lays the parts out once, so their heights are known. */
    private static void measure(List<Region> parts) {
        VBox box = new VBox();
        box.getChildren().addAll(parts);
        new Scene(new Group(box));
        box.applyCss();
        box.layout();
    }
}
