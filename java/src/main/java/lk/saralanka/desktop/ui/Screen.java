package lk.saralanka.desktop.ui;

/** A page of the main window. */
interface Screen {

    /** Called when the screen is shown: reads the data and puts the cursor in the first field. */
    void start();

    /** Called when another screen takes its place. */
    default void stop() {
    }
}
