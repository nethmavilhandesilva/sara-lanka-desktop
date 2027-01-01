package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.data.Json;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Says the bill total in Sinhala while the bill is printed. The server makes the sound. */
class BillAnnouncer {

    private static final Logger LOG = Logger.getLogger(BillAnnouncer.class.getName());
    private static final int TIMES = 3;

    private final Session session;
    /** Kept while it plays; otherwise it could be removed from memory in the middle of a word. */
    private MediaPlayer player;

    BillAnnouncer(Session session) {
        this.session = session;
    }

    void announce(double total) {
        String text = "බිල්පත් එකතුව රුපියල් " + SinhalaNumber.words(total) + " යි";
        session.run(() -> download(text), this::play, problem -> LOG.log(Level.FINE, "No announcement", problem));
    }

    private Path download(String text) {
        JsonObject answer = session.request("POST", "/tts/speak", Json.object("text", text)).getObject();
        try {
            Path file = Files.createTempFile("bill-total", ".mp3");
            file.toFile().deleteOnExit();
            return Files.write(file, Base64.getDecoder().decode(Json.textOrEmpty(answer, "audioContent")));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void play(Path file) {
        try {
            player = new MediaPlayer(new Media(file.toUri().toString()));
            player.setCycleCount(TIMES);
            player.play();
        } catch (MediaException e) {
            LOG.log(Level.WARNING, "This computer cannot play the announcement", e);
        }
    }
}
