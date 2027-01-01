package lk.saralanka.desktop;

import javafx.application.Application;

/** Starts the program. JavaFX needs a main class that is not the Application itself when it runs from a jar. */
public final class Launcher {

    private static final String SELF_CHECK = "--self-check=";

    private Launcher() {
    }

    public static void main(String[] args) {
        if (args.length == 1 && args[0].startsWith(SELF_CHECK)) {
            Application.launch(SelfCheck.class, args[0].substring(SELF_CHECK.length()));
        } else {
            Application.launch(DesktopApp.class, args);
        }
    }
}
