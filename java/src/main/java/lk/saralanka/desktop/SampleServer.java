package lk.saralanka.desktop;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.ApiResponse;
import lk.saralanka.desktop.data.DataLock;
import lk.saralanka.desktop.data.Json;
import lk.saralanka.desktop.data.ServerClient;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/** Imitates the hosted backend for the self check: a few records, and an empty answer to everything else. */
class SampleServer extends ServerClient {

    private static final JsonObject SALE = Json.object("id", 1, "customer_code", "SUN", "supplier_code", "NIM", "code", "CA", "item_code", "CA",
        "item_name", "කැරට් Carrot", "weight", 11.3, "price_per_kg", "100.00", "total", "1130.00", "packs", 2, "SupplierTotal", "1017.00",
        "SupplierPricePerKg", "90.00", "SupplierWeight", 11.3, "profit", "113.00", "bill_printed", "Y", "bill_no", "1001", "credit_transaction", "N",
        "supplier_bill_printed", "Y", "supplier_bill_no", "F51", "created_at", "2027-01-01T04:00:00.000000Z", "Date", "2027-01-01");
    private static final JsonObject LOAN = Json.object("id", 1, "customer_short_name", "SUN", "customer_id", 1, "loan_type", "today", "amount", -2500.5,
        "display_amount", "2,500.50", "description", "ණයට ගැනීම", "date", "2027-01-01", "Date", "2027-01-01", "created_at", "2027-01-01T04:00:00.000000Z");

    SampleServer(DataLock lock) {
        super("http://sample", lock);
    }

    @Override
    protected ApiResponse request(String method, String path, byte[] body, String contentType, String token, Duration timeout) {
        String address = path.replaceFirst("^/api", "").replaceFirst("\\?.*", "");
        return ApiResponse.ok(answer(address));
    }

    private static JsonElement list(JsonObject... records) {
        return Json.element(List.of(records));
    }

    private static JsonElement answer(String address) {
        switch (address) {
            case "/login":
                return Json.object("token", "sample", "user", Json.object("user_id", "sample", "role", "User"));
            case "/settings":
                return Json.object("value", LocalDate.now().toString());
            case "/customers":
                return list(Json.object("id", 1, "short_name", "SUN", "name", "සුනිල්", "telephone_no", "0771234567", "credit_limit", "5000.00"),
                    Json.object("id", 2, "short_name", "KAM", "name", "කමල් ශ්‍රී බණ්ඩාරනායක විජේසිංහ මුදියන්සේලාගේ", "credit_limit", "0.00"));
            case "/items":
                return list(Json.object("id", 1, "no", "CA", "type", "කැරට් Carrot", "bag_real_price", "0.50"));
            case "/suppliers":
                return list(Json.object("id", 1, "code", "NIM", "short_name", "NIM", "short_letter", "N", "name", "නිමල්", "dob", "1980-01-01"));
            case "/supplier-commissions":
                return list(Json.object("id", 1, "supplier_code", "NIM", "commission_type", "S", "commission_value", "10.00"));
            case "/allitems":
                return Json.object("items", list(Json.object("no", "CA", "type", "Carrot")));
            case "/sales":
                return Json.object("sales", list(SALE), "as_of", "1");
            case "/sales/changes":
                return Json.object("changed", list(), "ids", List.of(1), "as_of", "1");
            case "/suppliers/bill-status-summary":
                return Json.object("printed", list(Json.object("supplier_code", "NIM", "supplier_bill_no", "F51")), "unprinted", list());
            case "/suppliers/supplierloans":
                return Json.object("printed", list(Json.object("supplier_code", "NIM", "supplier_bill_no", "F51")));
            case "/customers-loans/data":
            case "/customers-loans/report":
                return Json.object("loans", list(Json.merge(LOAN.deepCopy(), Json.object("total_amount", 2500.5))), "settingDate", "2027-01-01");
            case "/item-report":
            case "/report/weight":
                return Json.object("sales", list(SALE));
            case "/sales-report":
                return Json.object("salesData", list(SALE));
            case "/sales-report/printed":
                return Json.object("data", Json.object("SUN", list(SALE)));
            case "/supplier-report":
                return Json.object("billed", Json.object("NIM - Bill: F51", list(SALE)), "nonBilled", list());
            case "/reports/salesadjustment/filter":
                return Json.object("entries", Json.object("data", list(Json.merge(SALE.deepCopy(), Json.object("type", "updated"))), "last_page", 1));
            case "/sales/profit-by-supplier":
                return list(Json.object("supplier_code", "NIM", "total_profit", "113.00"));
            case "/financial-report":
                return Json.object("data", Json.object("salesTotal", 1130, "supplierTotalCost", 1017, "commissionProfit", 113));
            case "/report-emails":
                return Json.object("emails", List.of("shop@example.com"));
            default:
                return new JsonObject();
        }
    }
}
