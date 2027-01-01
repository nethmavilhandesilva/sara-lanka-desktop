package lk.saralanka.desktop;

import lk.saralanka.desktop.data.LocalDb;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OldProgramTest {

    private static final String RECORDS = "local-records-example.sqlite";

    @TempDir
    Path folder;

    @Test
    void takesSettingsAndBillsOverOnce() throws IOException {
        Path oldFolder = Files.createDirectories(folder.resolve("old"));
        Files.writeString(oldFolder.resolve("config.json"), "{\"backendUrl\":\"https://example.com\",\"printerName\":\"Receipt\",\"other\":1}");
        try (LocalDb db = new LocalDb(oldFolder.resolve(RECORDS))) {
            db.run("INSERT INTO cache(key, value, at) VALUES ('/items', '[]', 1)");
        }
        Settings settings = new Settings(folder.resolve("new"));
        OldProgram.takeOver(settings, oldFolder);
        assertEquals("https://example.com", settings.get(Settings.BACKEND_URL, ""));
        assertEquals("Receipt", settings.get(Settings.PRINTER, ""));
        try (LocalDb db = new LocalDb(folder.resolve("new").resolve(RECORDS))) {
            assertEquals(1, db.all("SELECT * FROM cache").size());
        }
        settings.set(Settings.PRINTER, "Other");
        OldProgram.takeOver(settings, oldFolder);
        assertEquals("Other", settings.get(Settings.PRINTER, ""));
    }

    @Test
    void startsEmptyWithoutTheOldProgram() {
        Settings settings = new Settings(folder.resolve("new"));
        OldProgram.takeOver(settings, folder.resolve("nothing"));
        assertTrue(settings.isNew());
        assertFalse(Files.exists(folder.resolve("nothing")));
    }
}
