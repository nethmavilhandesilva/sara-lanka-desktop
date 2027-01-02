package lk.saralanka.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmallUpdatesTest {

    private static final byte[] DATA = {1};

    @TempDir
    Path folder;

    @Test
    void takesTheNewestAndDeletesWhatIsNotNeeded() throws IOException {
        SmallUpdates updates = new SmallUpdates(folder);
        assertNull(updates.newest("2.0.1"));
        for (String version : new String[] {"2.0.8", "2.0.9", "2.0.10"}) {
            updates.save(version, DATA);
        }
        assertEquals("2.0.10", updates.newest("2.0.1"));
        assertFalse(Files.exists(updates.jar("2.0.8")));
        assertNull(updates.newest("2.0.10"), "the installed program is as new");
        assertFalse(Files.exists(updates.jar("2.0.10")));
    }

    @Test
    void goesBackWhenAVersionDoesNotStart() throws IOException {
        SmallUpdates updates = new SmallUpdates(folder);
        updates.save("2.0.9", DATA);
        updates.save("2.0.10", DATA);
        updates.starting("2.0.10"); // for example the power failed
        assertEquals("2.0.10", updates.newest("2.0.1"));
        updates.starting("2.0.10");
        assertTrue(updates.isBroken("2.0.10"));
        assertEquals("2.0.9", updates.newest("2.0.1"));
        updates.starting("2.0.9");
        updates.started("2.0.9");
        assertFalse(updates.isBroken("2.0.9"));
        updates.setBroken("2.0.9");
        assertNull(updates.newest("2.0.1"), "the installed program is started");
    }
}
