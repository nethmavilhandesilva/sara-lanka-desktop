package lk.saralanka.desktop.ui;

import javafx.scene.image.Image;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.data.ApiException;
import lk.saralanka.desktop.data.ApiResponse;

import java.io.ByteArrayInputStream;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Reads pictures that are kept on the server. */
final class ServerPicture {

    private static final Logger LOG = Logger.getLogger(ServerPicture.class.getName());

    private ServerPicture() {
    }

    /**
     * Reads the picture in the background. Nothing happens when it cannot be read.
     *
     * @param folder where pictures without a folder in their name are kept
     * @param path   the name in the database
     * @param size   the picture is made smaller to fit in a square of this size
     */
    static void load(Session session, String folder, String path, double size, Consumer<Image> whenRead) {
        load(session, folder, path, size, whenRead, () -> { });
    }

    /** The same with an action for a picture that cannot be read. */
    static void load(Session session, String folder, String path, double size, Consumer<Image> whenRead, Runnable whenFailed) {
        String clean = path.replace("public/", "");
        String address = "/storage/" + (clean.contains("/") ? clean : folder + "/" + clean);
        session.run(() -> read(session, address, size), whenRead, problem -> {
            LOG.log(Level.FINE, "No picture", problem);
            whenFailed.run();
        });
    }

    private static Image read(Session session, String address, double size) {
        ApiResponse answer = session.getApi().file(address);
        Image image = answer.isOk() ? new Image(new ByteArrayInputStream(answer.getBody()), size, size, true, true) : null;
        if (image == null || image.isError()) {
            throw new ApiException(answer.getStatus(), "No picture at " + address);
        }
        return image;
    }
}
