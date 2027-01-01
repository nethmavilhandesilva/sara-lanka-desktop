package lk.saralanka.desktop.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Separator;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Texts;

/** The black menu at the left side of the master files and the loans, as on the website. */
class SideMenu extends VBox {

    private final String open;

    /** @param open the Sinhala text of the button whose page is shown, or null */
    SideMenu(String open) {
        this.open = open;
        getStyleClass().add("side-menu");
    }

    void addTitle(String text) {
        getChildren().add(Ui.label(Texts.tr(text), "side-title"));
    }

    void addLine() {
        getChildren().add(new Separator());
    }

    void addButton(String icon, String text, Runnable action, String... styleClasses) {
        Button button = Ui.button(Texts.tr(text), action, "side-button");
        button.setGraphic(Icons.get(icon, 18));
        button.setAlignment(Pos.CENTER_LEFT);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setFocusTraversable(false);
        button.getStyleClass().addAll(styleClasses);
        if (text.equals(open)) {
            button.getStyleClass().add("open-page");
        }
        getChildren().add(button);
    }
}
