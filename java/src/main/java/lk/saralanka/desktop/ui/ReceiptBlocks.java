package lk.saralanka.desktop.ui;

import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

/** The parts both receipts for the 80 mm printer are made of. Sizes are in pixels of 1/96 inch. */
class ReceiptBlocks {

    private final String family = Ui.fontFamily();
    private final double width;

    /** @param width the width that can be used */
    ReceiptBlocks(double width) {
        this.width = width;
    }

    Text text(String value, double size) {
        return text(value, size, FontWeight.NORMAL);
    }

    Text bold(String value, double size) {
        return text(value, size, FontWeight.BOLD);
    }

    private Text text(String value, double size, FontWeight weight) {
        Text text = new Text(value);
        text.setFont(Font.font(family, weight, size));
        // Shop name, address and customer code must never be wider than the paper
        double actual = text.getLayoutBounds().getWidth();
        if (actual > width) {
            text.setFont(Font.font(family, weight, size * width / actual));
        }
        return text;
    }

    Region centred(Node node) {
        StackPane box = new StackPane(node);
        box.setPrefWidth(width);
        return box;
    }

    /** One text at the left and one at the right. */
    Region spread(double above, Node left, Node right) {
        HBox box = new HBox(left, Ui.spacer(), right);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(above, 0, 0, 0));
        box.setPrefWidth(width);
        return box;
    }

    /** A line over the whole width, with white space above and below. */
    Region line(double above, double below) {
        Region line = new Region();
        line.setStyle("-fx-background-color: black;");
        line.setMinHeight(1);
        line.setPrefHeight(1);
        VBox box = new VBox(line);
        box.setPadding(new Insets(above, 0, below, 0));
        box.setPrefWidth(width);
        return box;
    }

    /** A text in a frame. */
    static HBox framed(Text text) {
        HBox box = new HBox(text);
        box.setAlignment(Pos.CENTER);
        box.setMinWidth(Region.USE_PREF_SIZE);
        box.setStyle("-fx-border-color: black; -fx-border-width: 2; -fx-padding: 0 6 0 6;");
        return box;
    }

    /** @param percents the widths of the columns */
    GridPane grid(double... percents) {
        GridPane grid = new GridPane();
        for (double percent : percents) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(percent);
            grid.getColumnConstraints().add(column);
        }
        grid.setPrefWidth(width);
        return grid;
    }

    static void add(GridPane grid, Text text, int column, int row, int span, HPos position) {
        grid.add(text, column, row, span, 1);
        GridPane.setHalignment(text, position);
    }
}
