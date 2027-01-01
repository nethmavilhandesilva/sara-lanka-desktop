package lk.saralanka.desktop;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * The words of the screens. The Sinhala text itself is the key, so it is shown unchanged in Sinhala and looked up in
 * english.json in English. A text without a translation stays in Sinhala. The file is the website's dictionary with
 * a few more words.
 */
public final class Texts {

    private static final JsonObject ENGLISH = load();
    private static boolean english;

    private Texts() {
    }

    private static JsonObject load() {
        try (InputStream file = Texts.class.getResourceAsStream("english.json")) {
            return Json.parse(new String(file.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void setEnglish(boolean value) {
        english = value;
    }

    public static boolean isEnglish() {
        return english;
    }

    public static String tr(String sinhala) {
        String translation = english ? Json.text(ENGLISH, sinhala.trim()) : null;
        return translation == null ? sinhala : translation;
    }
}
