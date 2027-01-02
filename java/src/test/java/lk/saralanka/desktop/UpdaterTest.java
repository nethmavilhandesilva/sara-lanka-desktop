package lk.saralanka.desktop;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdaterTest {

    private static JsonObject release(String tag, boolean isTest) {
        return Json.object("tag_name", tag, "prerelease", isTest, "draft", false);
    }

    @Test
    void comparesVersionsAsNumbers() {
        assertTrue(Updater.isNewer("2.0.10", "2.0.9"));
        assertTrue(Updater.isNewer("2.1.0", "2.0.99"));
        assertFalse(Updater.isNewer("2.0.9", "2.0.9"));
        assertFalse(Updater.isNewer("", "2.0.9"));
    }

    @Test
    void looksOnMondaysAndOnceWhenMondayWasMissed() {
        LocalDate monday = LocalDate.of(2027, 1, 4);
        assertTrue(Updater.isDue(monday, monday));
        assertFalse(Updater.isDue(monday, monday.plusDays(1)));
        assertFalse(Updater.isDue(monday.plusDays(2), monday.plusDays(6)));
        assertTrue(Updater.isDue(monday.minusDays(1), monday.plusDays(3)));
        assertTrue(Updater.isDue(LocalDate.MIN, monday.plusDays(3)));
    }

    @Test
    void findsTheNewestFinishedVersionOfThisProgram() {
        List<JsonObject> releases = List.of(release("v1.9.9", false), release("v2.0.4", false), release("v2.0.12", false), release("v2.1.0", true),
            release("java-preview", false));
        assertEquals("v2.0.12", Json.text(Updater.newest(Json.element(releases)), "tag_name"));
        assertNull(Updater.newest(Json.element(List.of(release("v1.2.6", false)))));
    }
}
