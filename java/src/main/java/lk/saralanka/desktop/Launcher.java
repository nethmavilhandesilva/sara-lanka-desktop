package lk.saralanka.desktop;

import javafx.application.Application;

import java.io.IOException;

/**
 * Starts the program, or the newest small update of it. JavaFX needs a main class that is not the Application itself when it
 * runs from a jar. This class always comes from the installed program, never from a small update.
 */
public final class Launcher {

    private static final String SELF_CHECK = "--self-check=";

    private Launcher() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].startsWith(SELF_CHECK)) {
            Application.launch(SelfCheck.class, args[0].substring(SELF_CHECK.length()));
            return;
        }
        SmallUpdates updates = new SmallUpdates(Settings.defaultFolder());
        String version = updates.newest(Updater.ownVersion());
        if (version == null) {
            Application.launch(DesktopApp.class, args);
        } else {
            startUpdate(updates, version, args);
        }
    }

    private static void startUpdate(SmallUpdates updates, String version, String[] args) throws IOException {
        updates.starting(version);
        try {
            NewerProgram program = new NewerProgram(updates.jar(version).toUri().toURL());
            Thread.currentThread().setContextClassLoader(program);
            Application.launch(program.loadClass(DesktopApp.class.getName()).asSubclass(Application.class), args);
        } catch (ClassNotFoundException | RuntimeException | LinkageError e) {
            e.printStackTrace();
            updates.setBroken(version); // the version before is started instead
            Restart.afterExit();
            System.exit(1);
        }
    }
}
