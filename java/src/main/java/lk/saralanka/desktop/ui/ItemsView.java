package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** The list of items (vegetables). */
class ItemsView extends MasterList {

    private static final String ADDRESS = "/items";

    ItemsView(Session session) {
        super(session, ADDRESS, Texts.tr("භාණ්ඩ ලැයිස්තුව (Items List)"), Texts.tr("+ නව භාණ්ඩයක් එකතු කරන්න"), Texts.tr("අංකය හෝ වර්ගය අනුව සොයන්න"));
        getTable().addColumn(Texts.tr("අංකය"), 160, "no");
        getTable().addColumn(Texts.tr("වර්ගය"), 400, "type");
        addActions(Texts.tr("යාවත්කාලීන"), Texts.tr("ඔබට මෙම භාණ්ඩය මකන්න අවශ්‍යද?"));
    }

    @Override
    List<JsonObject> sort(List<JsonObject> unsorted) {
        return unsorted.stream().sorted(Comparator.comparing((JsonObject item) -> Json.code(item, "no"))).collect(Collectors.toList());
    }

    @Override
    boolean isMatch(JsonObject item, String text) {
        return Json.code(item, "no").startsWith(text) || Json.code(item, "type").startsWith(text);
    }

    @Override
    void openForm(JsonObject item) {
        RecordForm form = new RecordForm(getScene().getWindow(), getSession(),
            Texts.tr(item == null ? "නව භාණ්ඩය එක් කරන්න (Add New Item)" : "අයිතමය සංස්කරණය කරන්න (Edit Item)"), item);
        Ui.upperCase(form.addText("no", Texts.tr("අංකය"), true));
        form.addText("type", Texts.tr("වර්ගය"), true);
        Ui.numeric(form.addText("bag_real_price", Texts.tr("පෙට්ටියක/කූඩයක/කෙසෙල් නැට් බර අඩු කිරීම"), true));
        form.show(item == null ? ADDRESS : ADDRESS + "/" + Json.id(item), item != null, this::saved);
    }
}
