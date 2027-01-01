package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.Button;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.function.Consumer;

/** The lines of the customer bill on the billing screen. */
class SaleTable extends RecordTable {

    private static final double SMALLEST_ITEM = 100;

    SaleTable(Consumer<JsonObject> whenClicked, Consumer<JsonObject> whenDeleted, Runnable whenRightClicked) {
        addTicks();
        addColumn(Texts.tr("සැපයුම්කරු"), 110, "supplier_code");
        addColumn(Texts.tr("කේතය"), 80, "item_code");
        addColumn(Texts.tr("අයිතමය"), 150, "item_name").setMinWidth(SMALLEST_ITEM);
        addNumberColumn(Texts.tr("බර(kg)"), 100, sale -> Ui.weight(Json.number(sale, "weight")));
        addNumberColumn(Texts.tr("මිල"), 90, sale -> Ui.money(Json.number(sale, "price_per_kg")));
        addNumberColumn(Texts.tr("අගය"), 130, sale -> Ui.money(totalOf(sale)));
        addNumberColumn(Texts.tr("මලු"), 60, sale -> String.valueOf(Json.integer(sale, "packs")));
        addControls("", 60, sale -> {
            Button button = Ui.button("✕", () -> whenDeleted.accept(sale), "delete-button");
            button.setFocusTraversable(false);
            return button;
        });
        setWhenClicked(whenClicked);
        setWhenRightClicked(whenRightClicked);
    }

    /** Weight x price, as on the printed bill. */
    static double totalOf(JsonObject sale) {
        return Json.number(sale, "weight") * Json.number(sale, "price_per_kg");
    }
}
