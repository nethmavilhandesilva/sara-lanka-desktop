package lk.saralanka.desktop;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/** What is chosen on this computer: server, printer, language, ... Kept in config.json in the data folder. */
public class Settings {

    public static final String BACKEND_URL = "backendUrl";
    public static final String PRINTER = "printerName";
    public static final String PRINT_MODE = "printMode";
    public static final String PAPER = "paper";
    public static final String LANGUAGE = "language";
    public static final String REMEMBERED_USER = "rememberedUser";
    public static final String LAST_BILL = "lastPrintedBill";

    /** "second" on the computer that uses the bills of another one. */
    public static final String ROLE = "role";
    public static final String SHARING = "sharing";
    public static final String SHARE_CODE = "shareCode";
    public static final String JOIN_CODE = "joinCode";
    public static final String MAIN_HOST = "mainHost";
    public static final String STATION = "station";

    /** The folder of version 1.x, beside the one of this program. */
    private static final String OLD_NAME = "Sara Lanka Desktop";
    private static final String NAME = "Sara Lanka Desktop Java";
    private static final String FILE = "config.json";

    private final Path folder;
    private final JsonObject values;

    public Settings(Path folder) {
        this.folder = folder;
        try {
            Files.createDirectories(folder);
            JsonElement saved = Files.exists(folder.resolve(FILE)) ? Json.parse(Files.readString(folder.resolve(FILE))) : null;
            values = saved != null && saved.isJsonObject() ? saved.getAsJsonObject() : new JsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The folder for the data of this computer. Version 1.x has its own, so both programs never open the same SQLite file. */
    public static Path defaultFolder() {
        String chosen = System.getenv("SARA_LANKA_DATA");
        return chosen != null ? Path.of(chosen) : folderOf(NAME);
    }

    private static Path folderOf(String name) {
        String home = System.getProperty("user.home");
        String system = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (system.contains("win")) {
            String appData = System.getenv("APPDATA");
            return appData != null ? Path.of(appData, name) : Path.of(home, "AppData", "Roaming", name);
        }
        return system.contains("mac") ? Path.of(home, "Library", "Application Support", name) : Path.of(home, ".config", name);
    }

    /** The data folder of version 1.x on this computer. */
    public static Path oldFolder() {
        String chosen = System.getenv("SARA_LANKA_OLD_DATA");
        return chosen != null ? Path.of(chosen) : folderOf(OLD_NAME);
    }

    /** True before anything was ever saved here. */
    public boolean isNew() {
        return values.size() == 0;
    }

    public Path getFolder() {
        return folder;
    }

    /** Returns the saved value, or the given one when nothing is saved. */
    public String get(String name, String otherwise) {
        String value = Json.text(values, name);
        return value == null || value.isEmpty() ? otherwise : value;
    }

    public JsonObject getObject(String name) {
        return Json.child(values, name);
    }

    /** Saves a text or JSON value; null removes it. */
    public void set(String name, Object value) {
        values.add(name, Json.element(value));
        try {
            Files.write(folder.resolve(FILE), Json.write(values).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
