package lk.saralanka.desktop;

import java.io.IOException;

/** Opens the installed program again as soon as this one has ended: two copies may not run at the same time. */
final class Restart {

    private Restart() {
    }

    static void afterExit() throws IOException {
        String program = System.getProperty("jpackage.app-path");
        if (program == null) {
            return; // not the installed program
        }
        String id = String.valueOf(ProcessHandle.current().pid());
        if (System.getProperty("os.name").startsWith("Windows")) {
            new ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command",
                "Wait-Process -Id " + id + " -ErrorAction SilentlyContinue; Start-Process '" + program.replace("'", "''") + "'").start();
        } else {
            // The program is <name>.app/Contents/MacOS/<name>
            new ProcessBuilder("/bin/sh", "-c", "while kill -0 \"$1\" 2>/dev/null; do sleep 0.3; done; /usr/bin/open \"${2%/Contents/MacOS/*}\"", "restart", id, program).start();
        }
    }
}
