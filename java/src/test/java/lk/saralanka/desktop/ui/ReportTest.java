package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReportTest {

    private static final JsonObject CARROT = Json.object("bill_no", "1001", "customer_code", "KAM", "supplier_code", "NIM", "item_code", "CA", "item_name", "Carrot",
        "packs", 2, "weight", 10, "price_per_kg", "100.00", "total", "1000.00", "SupplierTotal", "900.00", "Date", "2027-01-01");
    private static final JsonObject BEANS = Json.object("bill_no", "1002", "customer_code", "SUN", "supplier_code", "PER", "item_code", "BE", "item_name", "Beans",
        "packs", 1, "weight", 4, "price_per_kg", "50.00", "total", "200.00", "SupplierTotal", "180.00", "Date", "2027-01-01");

    @BeforeAll
    static void english() {
        Texts.setEnglish(true);
    }

    private static List<List<Object>> rows(Report report, Report.Kind kind) {
        return report.getRows().stream().filter(row -> row.getKind() == kind).map(Report.Row::getCells).collect(Collectors.toList());
    }

    private static List<Object> total(Report report) {
        List<List<Object>> totals = rows(report, Report.Kind.TOTAL);
        return totals.get(totals.size() - 1);
    }

    @Test
    void addsUpTheSalesOfAnItem() {
        List<Object> total = total(ItemReport.build(List.of(CARROT, BEANS), "2027-01-01", ""));
        assertEquals(List.of(3, 14.0, "", 1200.0), total.subList(1, 5));
        assertNull(ItemReport.build(List.of(), "2027-01-01", ""));
    }

    @Test
    void groupsSalesByCustomerAndBill() {
        Report report = SalesReport.build(List.of(CARROT, BEANS, CARROT), "2027-01-01", "");
        assertEquals(2, rows(report, Report.Kind.TOTAL).size());
        assertEquals(2000.0, rows(report, Report.Kind.TOTAL).get(0).get(4));
        List<List<Object>> excel = report.toExcel();
        assertEquals(2200.0, excel.get(excel.size() - 1).get(6));
    }

    @Test
    void takesTheCommissionOffThePriceSummary() {
        Report all = PriceSummary.build(List.of(CARROT, BEANS, CARROT), "", "", "2027-01-01");
        assertEquals(List.of("Beans", 1, 50.0, 4.0, 200.0), rows(all, Report.Kind.LINE).get(0));
        assertEquals(List.of("Carrot", 4, 100.0, 20.0, 2000.0), rows(all, Report.Kind.LINE).get(1));
        assertEquals(900.0, total(PriceSummary.build(List.of(CARROT, BEANS), "NIM", "", "2027-01-01")).get(1));
    }

    @Test
    void countsTheCashInHand() {
        JsonObject data = Json.object("salesTotal", 1200, "supplierTotalCost", 1080, "commissionProfit", 120, "loanRows",
            List.of(Json.object("description", "KAM", "received", 50, "paid", null), Json.object("description", "Petrol", "received", null, "paid", -30)));
        assertEquals(1200.0 - 100 + 50 - 1080 - 30, total(FinancialReport.build(data, "2027-01-01", 100)).get(1));
    }

    private static JsonObject loan(int id, String type, double amount, String date) {
        return Json.object("id", id, "customer_short_name", "KAM", "loan_type", type, "amount", amount, "date", date);
    }

    @Test
    void keepsTheBalanceOfEarlierDays() {
        List<JsonObject> loans = new ArrayList<>(List.of(loan(2, "old", 30, "2027-01-02"), loan(1, "today", -100, "2027-01-01")));
        List<List<Object>> lines = rows(LoanDetailReport.build(loans, "", "2027-01-02", "2027-01-02"), Report.Kind.LINE);
        assertEquals(1, lines.size());
        assertEquals(-30.0, lines.get(0).get(3));
        assertEquals(70.0, lines.get(0).get(6));
    }

    @Test
    void separatesBillsOfSuppliers() {
        JsonObject data = Json.object("billed", Json.object("NIM - Bill: F51", Json.element(List.of(Json.merge(Json.object("supplier_bill_no", "F51", "profit", 100), CARROT)))),
            "nonBilled", Json.element(List.of()));
        assertEquals(List.of(900.0, 100.0), total(SupplierSalesReport.build(data, "", "")).subList(6, 8));
        assertEquals(1, rows(SupplierSalesReport.build(data, "f51", ""), Report.Kind.LINE).size());
        assertNull(SupplierSalesReport.build(data, "F52", ""));
    }

    @Test
    void showsCreditBillsWithTheirBalance() {
        JsonObject data = Json.object("KAM", Json.element(List.of(Json.object("bill_no", "1001", "total", "500.00", "given_amount", "200.00", "created_at", "2027-01-01T04:00:00.000000Z"))));
        assertEquals(List.of(500.0, 200.0, 300.0), total(PrintedSalesReport.build(data, true, "2027-01-01", "")).subList(2, 5));
        assertNull(PrintedSalesReport.build(data, true, "2027-01-02", ""));
    }
}
