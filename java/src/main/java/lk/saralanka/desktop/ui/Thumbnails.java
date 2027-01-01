package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** The small pictures in the tables of customers and suppliers. A few are read at a time, and each only once. */
class Thumbnails {

    private static final double SIZE = 34;
    private static final int AT_A_TIME = 4;

    private final Session session;
    private final String folder;
    private final Map<String, Image> images = new HashMap<>();
    private final Deque<Runnable> waiting = new ArrayDeque<>();
    private int reading;

    Thumbnails(Session session, String folder) {
        this.session = session;
        this.folder = folder;
    }

    /** Shows one picture of the record. A click opens all its pictures large. */
    Node show(JsonObject record, String field) {
        String path = Json.textOrEmpty(record, field);
        if (path.isEmpty()) {
            return Ui.label(Texts.tr("නැත"));
        }
        ImageView view = new ImageView();
        StackPane frame = new StackPane(view);
        frame.getStyleClass().add("thumbnail");
        frame.setMinSize(SIZE, SIZE);
        frame.setMaxSize(SIZE, SIZE);
        frame.setOnMouseClicked(event -> PersonPicture.openLarge(session, folder, record, frame.getScene().getWindow()));
        if (images.containsKey(path)) {
            view.setImage(images.get(path));
        } else {
            waiting.add(() -> read(path, view));
            readNext();
        }
        return frame;
    }

    private void readNext() {
        while (reading < AT_A_TIME && !waiting.isEmpty()) {
            waiting.remove().run();
        }
    }

    private void read(String path, ImageView view) {
        if (images.containsKey(path)) { // read for another row in the meantime
            view.setImage(images.get(path));
            return;
        }
        reading++;
        ServerPicture.load(session, folder, path, SIZE, image -> finish(path, view, image), () -> finish(path, view, null));
    }

    private void finish(String path, ImageView view, Image image) {
        reading--;
        images.put(path, image);
        view.setImage(image);
        readNext();
    }
}
