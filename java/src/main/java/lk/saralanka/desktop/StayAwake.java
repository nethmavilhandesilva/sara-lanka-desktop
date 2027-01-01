package lk.saralanka.desktop;

import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Keeps the main computer from going to sleep while a second computer can be connected. The screen may still go dark. */
final class StayAwake {

    private static final Logger LOG = Logger.getLogger(StayAwake.class.getName());
    /** Asks Windows to stay awake until the program with this process id has ended. */
    private static final String WINDOWS = "$power = Add-Type -PassThru -Name Power -Namespace SaraLanka -MemberDefinition "
        + "'[DllImport(\"kernel32.dll\")] public static extern uint SetThreadExecutionState(uint state);'; "
        + "[void]$power::SetThreadExecutionState([uint32]2147483649); Wait-Process -Id ";

    private Process helper;

    void start() {
        if (helper != null) {
            return;
        }
        String system = System.getProperty("os.name");
        String id = String.valueOf(ProcessHandle.current().pid());
        try {
            if (system.startsWith("Windows")) {
                helper = new ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", WINDOWS + id).start();
            } else if (system.startsWith("Mac")) {
                helper = new ProcessBuilder("caffeinate", "-i", "-w", id).start();
            }
        } catch (IOException e) {
            LOG.log(Level.WARNING, "The computer may go to sleep", e);
        }
    }

    void stop() {
        if (helper != null) {
            helper.destroy();
            helper = null;
        }
    }
}
