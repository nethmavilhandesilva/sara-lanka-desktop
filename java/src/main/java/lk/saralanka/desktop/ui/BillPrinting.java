package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.stage.Window;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.ApiException;
import lk.saralanka.desktop.data.Json;

import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/** What follows F1 (print) and F5 (hold), without letting the cashier wait for the server. */
class BillPrinting {

    private static final Logger LOG = Logger.getLogger(BillPrinting.class.getName());

    private final Session session;
    private final Settings settings;
    private final SalesModel model;
    private final BillPrinter printer;
    private final BillAnnouncer announcer;
    private int running;

    BillPrinting(Session session, Settings settings, SalesModel model, BillPrinter printer) {
        this.session = session;
        this.settings = settings;
        this.model = model;
        this.printer = printer;
        announcer = new BillAnnouncer(session);
    }

    boolean isRunning() {
        return running > 0;
    }

    /** The customer's loan. Waits for the server; not for the JavaFX thread. */
    double readLoan(String customerCode) {
        return Json.number(session.request("POST", "/get-loan-amount", Json.object("customer_short_name", customerCode)).getObject(), "total_loan_amount");
    }

    private double readLoanOrZero(String customerCode) {
        try {
            return readLoan(customerCode);
        } catch (ApiException e) {
            return 0; // the bill is printed without the loan
        }
    }

    /** Moves lines to the unprinted list. */
    void hold(List<Long> ids, Runnable whenFailed) {
        model.mark(ids, "bill_printed", "N");
        session.save(() -> session.request("POST", "/sales/mark-all-processed", Json.object("sales_ids", ids)), answer -> model.refresh(), problem -> {
            LOG.log(Level.WARNING, "Hold failed", problem);
            model.mark(ids, "bill_printed", null);
            whenFailed.run();
        });
    }

    /** What the server answered for a bill that can now be printed. */
    private static final class Numbered {
        private final String billNo;
        private final String printToken;
        private final double loan;

        Numbered(String billNo, String printToken, double loan) {
            this.billNo = billNo;
            this.printToken = printToken;
            this.loan = loan;
        }
    }

    /**
     * Saves the bill as printed, gets its number and sends it to the printer.
     *
     * @param whenPrinted called after the bill went to the printer
     * @param whenFailed  gets the message for the cashier; the lines are on the screen's list again
     */
    void print(List<JsonObject> lines, String phoneNo, boolean combine, Window window, Runnable whenPrinted, Consumer<String> whenFailed) {
        List<Long> ids = lines.stream().map(Json::id).collect(Collectors.toList());
        String customer = Json.textOrEmpty(lines.get(0), "customer_code");
        boolean isReprint = lines.stream().allMatch(sale -> "Y".equals(Json.text(sale, "bill_printed")));
        if (!isReprint) {
            model.setPrinting(ids, true);
        }
        running++;
        session.print(() -> markPrinted(ids, customer, phoneNo), numbered -> {
            running--;
            model.mark(ids, "bill_printed", "Y");
            model.mark(ids, "bill_no", numbered.billNo);
            model.setPrinting(ids, false);
            Bill bill = new Bill(numbered.billNo, customer, numbered.loan, lines, combine);
            settings.set(Settings.LAST_BILL, Json.object("billNo", numbered.billNo, "total", bill.getTotal()));
            whenPrinted.run();
            String problem = printer.print(printer.layOut(bill), window);
            if (problem != null) {
                Ui.message(window, Texts.tr("බිල සුරැකිණි, නමුත් කඩදාසියේ මුද්‍රණය වුණේ නැත. මුද්‍රකය පරීක්ෂා කර, මුද්‍රණය කළ ලැයිස්තුවෙන් නැවත මුද්‍රණය කරන්න.")
                    + "\n\n" + problem);
            }
            confirm(numbered.printToken);
            announcer.announce(bill.getTotal());
            model.refresh();
        }, problem -> {
            running--;
            LOG.log(Level.WARNING, "Printing failed", problem);
            model.setPrinting(ids, false);
            String reason = problem.getMessage() == null ? "" : "\n" + problem.getMessage();
            whenFailed.accept(Texts.tr("මුද්‍රණය කිරීමේදී දෝෂයක් ඇති විය. / Printing failed, please try again.") + reason);
        });
    }

    /** Sending it again is safe: the server gives the same records and the same bill number. */
    private Numbered markPrinted(List<Long> ids, String customer, String phoneNo) {
        double loan = readLoanOrZero(customer);
        // defer_sms: the SMS is sent by confirm-print, so the bill does not wait for it
        JsonObject body = Json.object("sales_ids", ids, "telephone_no", phoneNo, "customer_code", customer, "customer_name", customer, "loan_amount", loan,
            "defer_sms", true);
        JsonObject answer = session.requestWithRetry("/sales/mark-printed", body, Session.FEW_TRIES);
        String billNo = Json.textOrEmpty(answer, "bill_no");
        if (!"success".equals(Json.text(answer, "status")) || billNo.isEmpty()) { // never print a bill without its number
            throw new ApiException(422, Json.textOrEmpty(answer, "message"));
        }
        return new Numbered(billNo, Json.text(answer, "print_token"), loan);
    }

    /** Now that the bill is printed, the server sends its SMS and email copy. */
    private void confirm(String printToken) {
        session.run(() -> session.requestWithRetry("/sales/confirm-print", Json.object("print_token", printToken), Session.MANY_TRIES), answer -> { },
            problem -> LOG.log(Level.WARNING, "Bill SMS / email request failed", problem));
    }
}
