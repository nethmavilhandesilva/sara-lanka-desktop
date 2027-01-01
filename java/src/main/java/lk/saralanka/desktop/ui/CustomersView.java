package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

/** The list of customers. */
class CustomersView extends MasterList {

    private static final String ADDRESS = "/customers";
    private static final String FOLDER = "customers";

    CustomersView(Session session) {
        super(session, ADDRESS, Texts.tr("පාරිභෝගික ලැයිස්තුව"), Texts.tr("+ නව පාරිභෝගිකයෙකු එකතු කරන්න"),
            Texts.tr("කෙටි නම අනුව සොයන්න (Search by Short Name)..."));
        Thumbnails pictures = new Thumbnails(session, FOLDER);
        RecordTable table = getTable();
        table.addControls(Texts.tr("ඡායාරූපය"), 90, customer -> pictures.show(customer, "profile_pic"));
        table.addColumn(Texts.tr("කෙටි නම"), 110, "short_name");
        table.addColumn(Texts.tr("සම්පූර්ණ නම"), 220, "name");
        table.addColumn(Texts.tr("දුරකථන අංකය"), 130, customer -> phoneOf(customer));
        table.addControls("NIC (F / B)", 110, customer -> bothSides(pictures, customer));
        table.addColumn(Texts.tr("ණය සීමාව (Rs.)"), 130, customer -> "Rs. " + Ui.money(Json.number(customer, "credit_limit")));
        addActions(Texts.tr("යාවත්කාලීන"), Texts.tr("මෙම පාරිභෝගිකයා මකන්නද?"));
    }

    private static String phoneOf(JsonObject customer) {
        String phone = Json.textOrEmpty(customer, "telephone_no");
        return phone.isEmpty() ? Texts.tr("නැත") : phone;
    }

    /** Both sides of the identity card. */
    static Node bothSides(Thumbnails pictures, JsonObject person) {
        HBox sides = new HBox(6, pictures.show(person, "nic_front"), pictures.show(person, "nic_back"));
        sides.setStyle("-fx-alignment: center;");
        return sides;
    }

    @Override
    boolean isMatch(JsonObject customer, String text) {
        return Json.code(customer, "short_name").startsWith(text);
    }

    @Override
    void openForm(JsonObject customer) {
        RecordForm form = new RecordForm(getScene().getWindow(), getSession(),
            Texts.tr(customer == null ? "පාරිභෝගිකයා එක් කරන්න" : "පාරිභෝගිකයා සංස්කරණය කරන්න"), customer);
        TextField shortName = Ui.upperCase(form.addText("short_name", Texts.tr("කෙටි නම *"), true));
        form.addText("name", Texts.tr("සම්පූර්ණ නම *"), true);
        form.addText("telephone_no", Texts.tr("දුරකථන අංකය"), false);
        form.addText("ID_NO", Texts.tr("හැඳුනුම්පත් අංකය"), false);
        form.addLongText("address", Texts.tr("ලිපිනය"), false);
        form.addPicture("profile_pic", "PROFILE PIC", FOLDER);
        form.addPicture("nic_front", "NIC FRONT", FOLDER);
        form.addPicture("nic_back", "NIC BACK", FOLDER);
        addCreditLimit(form, customer);
        form.setCheck(() -> isTaken(shortName.getText(), customer) ? Texts.tr("මෙම කෙටි නම දැනටමත් පවතිනවා.") : null);
        form.show(customer == null ? ADDRESS : ADDRESS + "/update/" + Json.id(customer), false, this::saved);
    }

    private boolean isTaken(String shortName, JsonObject customer) {
        return getRecords().stream().anyMatch(other -> other != customer && Json.code(other, "short_name").equals(Json.code(shortName)));
    }

    /** A new customer's limit can be entered after the password. An existing limit can always be changed. */
    private static void addCreditLimit(RecordForm form, JsonObject customer) {
        TextField limit = Ui.numeric(Ui.field("", 160));
        limit.setText(Ui.plainNumber(Json.number(customer, "credit_limit")));
        form.addValue("credit_limit", () -> limit.getText().isEmpty() ? "0" : limit.getText());
        if (customer == null) {
            form.addRow("Password (Unlock Credit Limit)", new ManagerPassword(limit));
        }
        if (customer == null || Json.number(customer, "credit_limit") > 0) {
            form.addRow(Texts.tr("ණය සීමාව (Rs.)"), limit);
        }
    }
}
