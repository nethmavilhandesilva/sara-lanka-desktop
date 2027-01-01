package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BillTest {

    private static JsonObject sale(int id, String item, double weight, double price) {
        return Json.object("id", id, "supplier_code", "nim", "item_code", item, "weight", String.valueOf(weight), "price_per_kg", price, "packs", 2);
    }

    private final List<JsonObject> sales = List.of(sale(1, "CA", 11.3, 100), sale(2, "TO", 5, 60), sale(3, "CA", 2, 100));

    @Test
    void addsUpWeightTimesPrice() {
        Bill bill = new Bill("1", "KAM", 0, sales, false);
        assertEquals(3, bill.getLines().size());
        assertEquals(1630, bill.getTotal(), 0.001);
        assertEquals(6, bill.getPacks());
    }

    @Test
    void combinesLinesOfTheSameItemAndPrice() {
        Bill bill = new Bill("1", "KAM", 0, sales, true);
        assertEquals(2, bill.getLines().size());
        assertEquals(13.3, bill.getLines().get(0).getWeight(), 0.001);
        assertEquals(1630, bill.getTotal(), 0.001);
    }

    @Test
    void roundsMoneyLikeTheWebsite() {
        assertEquals("304,548.13", Ui.money(304548.125));
    }

    @Test
    void writesAmountsInSinhalaWords() {
        assertEquals("එක දහස් දෙසිය පණස්පහ", SinhalaNumber.words(1255));
        assertEquals("බිංදුව", SinhalaNumber.words(0));
    }
}
