package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

/** The photo of a customer or supplier. A click opens it large, together with the pictures of the identity card. */
class PersonPicture extends StackPane {

    private static final double LARGE = 320;

    private final Session session;
    private final String folder;
    private final double size;
    private final ImageView photo = new ImageView();
    private JsonObject person;

    /** @param folder where photos without a folder in their name are kept on the server */
    PersonPicture(Session session, String folder, double size) {
        this.session = session;
        this.folder = folder;
        this.size = size;
        photo.setFitWidth(size);
        photo.setFitHeight(size);
        photo.setPreserveRatio(true);
        getStyleClass().add("person-picture");
        getChildren().add(photo);
        setMaxSize(size, size);
        setOnMouseClicked(event -> openLarge(session, folder, person, getScene().getWindow()));
        show(null);
    }

    /** Shows the photo of this record; nothing for null or a record without a photo. */
    final void show(JsonObject record) {
        if (person != null && record != null && Json.id(person) == Json.id(record)) {
            return;
        }
        person = record;
        photo.setImage(null);
        Ui.setShown(this, false);
        String path = Json.textOrEmpty(record, "profile_pic");
        if (!path.isEmpty()) {
            ServerPicture.load(session, folder, path, size, image -> {
                if (record == person) { // nobody else was chosen in the meantime
                    photo.setImage(image);
                    Ui.setShown(this, true);
                }
            });
        }
    }

    /** Opens a window with the photo and both sides of the identity card. */
    static void openLarge(Session session, String folder, JsonObject person, Window owner) {
        HBox pictures = new HBox(20, large(session, folder, Texts.tr("ප්‍රධාන රූපය"), Json.textOrEmpty(person, "profile_pic")),
            large(session, folder, Texts.tr("NIC ඉදිරිපස"), Json.textOrEmpty(person, "nic_front")),
            large(session, folder, Texts.tr("NIC පසුපස"), Json.textOrEmpty(person, "nic_back")));
        pictures.setStyle("-fx-padding: 20; -fx-font-family: '" + Ui.fontFamily() + "';");
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(Json.textOrEmpty(person, "name"));
        stage.setScene(new Scene(pictures));
        stage.show();
    }

    private static VBox large(Session session, String folder, String title, String path) {
        StackPane frame = new StackPane(Ui.label(Texts.tr("ඡායාරූපයක් නොමැත")));
        frame.setPrefSize(LARGE, LARGE);
        if (!path.isEmpty()) {
            ServerPicture.load(session, folder, path, LARGE, image -> frame.getChildren().setAll(new ImageView(image)));
        }
        VBox box = new VBox(8, Ui.label(title), frame);
        box.setAlignment(Pos.CENTER);
        return box;
    }
}
