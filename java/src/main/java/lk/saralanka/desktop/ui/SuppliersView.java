package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.control.TextField;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.List;

/** The list of suppliers. */
class SuppliersView extends MasterList {

    private static final String ADDRESS = "/suppliers";
    private static final String FOLDER = "suppliers/profiles";

    /** @param showBirthdays opens the birthday report */
    SuppliersView(Session session, Runnable showBirthdays) {
        super(session, ADDRESS, Texts.tr("📦 සැපයුම්කරුවන් (Suppliers)").replace("📦 ", ""), Texts.tr("+ නව සැපයුම්කරු"), Texts.tr("සොයන්න..."));
        Thumbnails pictures = new Thumbnails(session, FOLDER);
        RecordTable table = getTable();
        table.addColumn(Texts.tr("කෙටි නම"), 90, supplier -> textOrDashes(supplier, "short_name"));
        table.addColumn(Texts.tr("නම"), 160, "name");
        table.addColumn(Texts.tr("කෙ අකුර"), 70, supplier -> textOrDashes(supplier, "short_letter"));
        table.addControls(Texts.tr("ඡායාරූපය"), 90, supplier -> pictures.show(supplier, "profile_pic"));
        table.addColumn(Texts.tr("සංකේතය"), 90, "code");
        table.addColumn(Texts.tr("උපන් දිනය"), 100, supplier -> textOrDashes(supplier, "dob"));
        table.addColumn("Telephone_no", 110, "telephone_no");
        table.addColumn(Texts.tr("ලිපිනය"), 160, "address");
        table.addControls("NIC (F/B)", 110, supplier -> CustomersView.bothSides(pictures, supplier));
        addActions(Texts.tr("සංස්කරණය"), Texts.tr("මෙම සැපයුම්කරු මකන්නද?"));
        getChildren().add(Ui.button(Texts.tr("උපන් දින වාර්තාව (Birthday Report)"), showBirthdays));
    }

    private static String textOrDashes(JsonObject supplier, String field) {
        String text = Json.textOrEmpty(supplier, field);
        return text.isEmpty() ? "---" : text;
    }

    @Override
    boolean isMatch(JsonObject supplier, String text) {
        return List.of("code", "name", "short_name", "short_letter").stream().anyMatch(field -> Json.code(supplier, field).startsWith(text))
            || Json.code(supplier, "address").contains(text);
    }

    @Override
    void openForm(JsonObject supplier) {
        boolean isNew = supplier == null;
        RecordForm form = new RecordForm(getScene().getWindow(), getSession(),
            Texts.tr(isNew ? "+ නව සැපයුම්කරු" : "✏️ සැපයුම්කරු සංස්කරණය").replace("✏️ ", ""), supplier);
        TextField shortName = form.addText("short_name", Texts.tr("කෙටි නම (Short Name)"), isNew);
        form.addText("name", Texts.tr("නම (Name)"), true);
        Ui.upperCase(form.addText("short_letter", Texts.tr("කෙ අකුර (Short Letter)"), false));
        if (isNew) {
            // The code of a new supplier is the short name in capitals; the sales use it
            form.addValue("code", () -> Json.code(shortName.getText()));
            form.addText("telephone_no", Texts.tr("දුරකථන අංකය (Telephone No)"), true);
            form.setCheck(() -> isTaken(shortName.getText()) ? Texts.tr("මෙම කෙටි නම දැනටමත් පවතිනවා.") : null);
        } else {
            Ui.upperCase(form.addText("code", Texts.tr("කේතය (Code)"), true));
        }
        form.addDate("dob", Texts.tr("උපන් දිනය (Date of Birth)"), true);
        form.addLongText("address", Texts.tr("ලිපිනය (Address)"), true);
        form.addPicture("profile_pic", Texts.tr("ඡායාරූපය"), FOLDER);
        form.addPicture("nic_front", "NIC (Front)", FOLDER);
        form.addPicture("nic_back", "NIC (Back)", FOLDER);
        form.show(isNew ? ADDRESS : ADDRESS + "/" + Json.id(supplier), !isNew, this::saved);
    }

    private boolean isTaken(String code) {
        return getRecords().stream().anyMatch(supplier -> Json.code(supplier, "code").equals(Json.code(code)));
    }
}
