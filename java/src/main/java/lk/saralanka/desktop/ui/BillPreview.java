package lk.saralanka.desktop.ui;

import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import lk.saralanka.desktop.Texts;

/** A window that shows the bill as it will be printed (F2). */
class BillPreview {

    private static final double HEIGHT = 650;
    private static final double PAGE_GAP = 30;
    /** Space beside the bill for the scroll bar. */
    private static final double SCROLL_BAR = 50;

    private final Stage stage = new Stage();
    private boolean printWanted;

    /** @param printKey the key that prints on this screen */
    BillPreview(Window owner, Printout bill, KeyCode printKey) {
        VBox paper = new VBox();
        paper.setSpacing(bill.isPartPerPage() ? PAGE_GAP : 0);
        paper.getChildren().addAll(bill.getParts());
        paper.setStyle("-fx-background-color: white; -fx-padding: 12;");
        ScrollPane scroll = new ScrollPane(paper);
        HBox buttons = new HBox(10, Ui.spacer(), Ui.button(printKey.getName() + " " + Texts.tr("මුද්‍රණය"), this::print, "primary-button"), Ui.button(Texts.tr("වසන්න"), stage::close));
        buttons.setStyle("-fx-padding: 10; -fx-font-family: '" + Ui.screenFont() + "';");
        // The look is only for the buttons: the bill must be shown as it is printed
        buttons.getStyleClass().add("root");
        buttons.getStylesheets().setAll(owner.getScene().getStylesheets());
        BorderPane pane = new BorderPane(scroll);
        pane.setBottom(buttons);
        Scene scene = new Scene(pane, paper.prefWidth(-1) + SCROLL_BAR, HEIGHT);
        scene.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                stage.close();
            } else if (event.getCode() == printKey) {
                print();
            }
        });
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(Texts.tr("පෙරදසුන"));
        stage.setScene(scene);
    }

    private void print() {
        printWanted = true;
        stage.close();
    }

    /** Waits until the window is closed. Returns true when the cashier chose to print. */
    boolean showAndAsk() {
        stage.showAndWait();
        return printWanted;
    }
}
