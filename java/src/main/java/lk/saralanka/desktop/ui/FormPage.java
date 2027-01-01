package lk.saralanka.desktop.ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** A white card in the middle of the window: the login and set-up pages. */
class FormPage extends ScrollPane {

    private final VBox card = new VBox(12);
    private final Label error = new Label();

    FormPage(String title, String subtitle) {
        getStyleClass().add("form-page");
        setFitToWidth(true);
        setFitToHeight(true);
        card.getStyleClass().add("form-card");
        card.getChildren().addAll(Ui.label(title, "form-title"), wrapped(subtitle, "form-subtitle"));
        error.getStyleClass().add("error-box");
        error.setWrapText(true);
        showError(null);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane background = new StackPane(card);
        background.setAlignment(Pos.CENTER);
        setContent(background);
    }

    static Label wrapped(String text, String styleClass) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add(styleClass);
        return label;
    }

    void add(Node... nodes) {
        card.getChildren().addAll(nodes);
    }

    /** Adds the place where errors are shown. */
    void addErrorBox() {
        card.getChildren().add(error);
    }

    /** Shows the message; null hides it. */
    final void showError(String message) {
        error.setText(message);
        Ui.setShown(error, message != null);
    }
}
