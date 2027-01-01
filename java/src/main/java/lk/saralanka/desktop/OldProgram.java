package lk.saralanka.desktop;

import lk.saralanka.desktop.data.LocalDb;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Takes over the settings and the unprinted bills of version 1.x when this program is started for the first time.
 * Every line has a key that the server accepts once, so nothing is saved twice. The old files are not changed.
 */
final class OldProgram {

    private static final Logger LOG = Logger.getLogger(OldProgram.class.getName());
    private static final String RECORDS = "local-records-";
    private static final List<String> TAKEN = List.of(Settings.BACKEND_URL, Settings.PRINTER, Settings.PRINT_MODE, Settings.ROLE, Settings.SHARING,
        Settings.SHARE_CODE, Settings.JOIN_CODE, Settings.MAIN_HOST, Settings.STATION);

    private OldProgram() {
    }

    static void takeOver(Settings settings, Path oldFolder) {
        if (!settings.isNew() || !Files.exists(oldFolder.resolve("config.json"))) {
            return;
        }
        try (Stream<Path> files = Files.list(oldFolder)) {
            for (Path file : files.filter(OldProgram::isRecordFile).collect(Collectors.toList())) {
                Path copy = settings.getFolder().resolve(file.getFileName());
                if (!Files.exists(copy)) {
                    try (LocalDb old = new LocalDb(file)) {
                        old.backupTo(copy);
                    }
                }
            }
            Settings old = new Settings(oldFolder);
            TAKEN.stream().filter(name -> !old.get(name, "").isEmpty()).forEach(name -> settings.set(name, old.get(name, "")));
        } catch (IOException | LocalDb.DatabaseException e) {
            LOG.log(Level.SEVERE, "The data of the old program was not taken over", e);
        }
    }

    private static boolean isRecordFile(Path file) {
        String name = file.getFileName().toString();
        return name.startsWith(RECORDS) && name.endsWith(".sqlite");
    }
}
