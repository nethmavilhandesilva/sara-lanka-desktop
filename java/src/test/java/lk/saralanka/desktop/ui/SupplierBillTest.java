package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SupplierBillTest {

    private static JsonObject line(String customer, double weight, double supplierTotal) {
        return Json.object("customer_code", customer, "item_name", "Tomato", "weight", weight, "price_per_kg", "60.00", "packs", 1,
            "SupplierPricePerKg", 54, "SupplierTotal", supplierTotal);
    }

    private final SupplierBill bill = new SupplierBill("NIM", List.of(line("KAM", 5, 270), line("SUN", 4, 216), line("kam", 1, 54)), 150, 100, 0);

    @Test
    void takesCommissionAdvanceAndPaymentOff() {
        assertEquals(600, bill.getGross(), 0.001);
        assertEquals(60, bill.getCommission(), 0.001);
        assertEquals(290, bill.getToPay(), 0.001);
    }

    @Test
    void combinesOnlyLinesOfTheSameCustomer() {
        List<JsonObject> lines = bill.getPrintedLines(true);
        assertEquals(2, lines.size());
        assertEquals(6, Json.number(lines.get(0), "weight"), 0.001);
        assertEquals(3, bill.getPrintedLines(false).size());
    }

    @Test
    void recognisesMobileNumbers() {
        assertEquals("0771234567", PhoneNumber.mobile("+94 77 123 4567"));
        assertEquals("0771234567", PhoneNumber.mobile("771234567"));
        assertEquals("", PhoneNumber.mobile("0662284697"));
    }
}
