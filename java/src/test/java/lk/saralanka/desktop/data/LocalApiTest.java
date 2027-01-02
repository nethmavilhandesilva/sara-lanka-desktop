package lk.saralanka.desktop.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Entering bills while the server answers only the login and the lists, and is away for everything else. */
class LocalApiTest {

    private static final String TOKEN = "token";

    @TempDir
    Path folder;
    private LocalApi api;

    /** Imitates the server. */
    private static class FakeServer extends ServerClient {

        FakeServer(DataLock lock) {
            super("http://unused", lock);
        }

        @Override
        protected ApiResponse request(String method, String path, byte[] body, String contentType, String token, Duration timeout) {
            switch (path) {
                case "/api/login":
                    return ApiResponse.ok(Json.object("token", TOKEN, "user", Json.object("user_id", "c1", "role", "User")));
                case "/api/items":
                    return ApiResponse.ok(Json.element(List.of(Json.object("no", "CA", "type", "Carrot", "bag_real_price", "0.50"))));
                case "/api/supplier-commissions":
                    return ApiResponse.ok(Json.element(List.of(Json.object("supplier_code", "NIM", "commission_type", "S", "commission_value", "10"))));
                case "/api/suppliers/screen?summary=0&supplier=NIM":
                    return ApiResponse.ok(Json.object("bill_v", "1", "bill", Json.object("details", List.of(Json.object("id", 7)), "loan", 50)));
                default:
                    throw new OfflineException(true);
            }
        }
    }

    @BeforeEach
    void logIn() {
        DataLock lock = new DataLock();
        api = new LocalApi(new LocalDb(folder.resolve("test.sqlite")), lock, new FakeServer(lock), count -> false);
        assertTrue(api.handle(ApiRequest.json("POST", "/login", new JsonObject(), null)).isOk());
    }

    @AfterEach
    void close() {
        api.close();
    }

    private ApiResponse call(String method, String address, JsonElement body) {
        return api.handle(ApiRequest.json(method, address, body, TOKEN));
    }

    private JsonObject enter(String key, String item) {
        JsonObject line = Json.object("client_key", key, "supplier_code", "NIM", "customer_code", "kam", "item_code", item, "item_name", "Carrot",
            "weight", 12.3, "price_per_kg", 100, "total", 1230, "packs", 2);
        return Json.objects(call("POST", "/sales/bulk-store", Json.object("lines", List.of(line))).getObject(), "results").get(0);
    }

    @Test
    void savesALineWithTheAmountsOfTheServer() {
        JsonObject sale = Json.child(enter("a", "CA"), "sale");
        assertTrue(Json.id(sale) > LocalDb.LOCAL_ID_BASE);
        assertEquals("KAM", Json.text(sale, "customer_code"));
        assertEquals(11.3, Json.number(sale, "weight"), 0.0001); // without the two bags
        assertEquals(1017, Json.number(sale, "SupplierTotal"), 0.0001);
    }

    @Test
    void savesALineThatIsSentTwiceOnlyOnce() {
        enter("a", "CA");
        enter("a", "CA");
        assertEquals(1, api.localCount());
    }

    @Test
    void refusesAnUnknownItem() {
        assertFalse(Json.isTrue(enter("a", "ZZ"), "ok"));
    }

    @Test
    void keepsTheBillWhenPrintingIsNotPossible() {
        long id = Json.id(Json.child(enter("a", "CA"), "sale"));
        assertEquals(503, call("POST", "/sales/mark-printed", Json.object("sales_ids", List.of(id))).getStatus());
        assertEquals(1, Json.objects(call("GET", "/sales", null).getObject(), "sales").size());
    }

    @Test
    void showsASupplierBillAgainWithoutTheServer() {
        String known = "/suppliers/known-bill?supplier=NIM";
        assertFalse(call("GET", known, null).getObject().has("bill"), "never read");
        call("GET", "/suppliers/screen?summary=0&supplier=NIM", null);
        enter("a", "CA");
        JsonObject bill = Json.child(call("GET", known, null).getObject(), "bill");
        assertEquals(2, Json.objects(bill, "details").size()); // the line of the server and the new one
        assertEquals(50, Json.number(bill, "loan"), 0.0001);
        call("POST", "/suppliers/mark-as-printed", Json.object("supplier_code", "NIM", "transaction_ids", List.of(7)));
        assertFalse(call("GET", known, null).getObject().has("bill"), "these lines have a bill number now");
    }

    @Test
    void asksForALogin() {
        ApiRequest request = new ApiRequest("GET", "/sales", "".getBytes(StandardCharsets.UTF_8), null, null, ApiRequest.MAIN_STATION, false);
        assertEquals(401, api.handle(request).getStatus());
    }
}
