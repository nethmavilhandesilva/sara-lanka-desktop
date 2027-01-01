package lk.saralanka.desktop.ui;

import javafx.geometry.Pos;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** The parts both bills for the "A4" setting are made of: 98 mm wide, nine lines on a page. Sizes are in millimetres. */
class A4Blocks {

    /** One millimetre in pixels of 1/96 inch. */
    static final double MM = 96 / 25.4;
    static final double WIDTH = 98 * MM;
    static final double INNER = WIDTH - 2 * 2.6 * MM;
    static final int LINES_PER_PAGE = 9;
    static final double TINY = 2.4;
    static final double SMALL = 2.6;
    static final double NORMAL = 2.9;
    static final double LARGE = 3.6;
    static final double TITLE = 4.6;

    private static final String CELL = "-fx-border-color: black; -fx-border-width: 0.7; -fx-padding: 3;";

    private final String family = Ui.fontFamily();
    private final LocalDateTime now = LocalDateTime.now();

    String date() {
        return now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
    }

    String time() {
        return now.format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    static VBox page() {
        VBox page = new VBox(1.6 * MM);
        page.setPrefWidth(INNER);
        return page;
    }

    static int pageCount(int lines) {
        return Math.max(1, (lines + LINES_PER_PAGE - 1) / LINES_PER_PAGE);
    }

    Text text(String value, double size) {
        Text text = new Text(value);
        text.setFont(Font.font(family, FontWeight.BOLD, size * MM));
        return text;
    }

    Region centred(String value, double size) {
        return new StackPane(text(value, size));
    }

    /** Shop name, address and phone number. */
    Region shop() {
        VBox shop = new VBox(0.7 * MM, text(Shop.name(), TITLE), text(Texts.tr("දඹුල්ල විශේෂ ආර්ථික මධ්‍යස්ථානය"), NORMAL),
            text(Texts.tr("දුරකථන:") + " " + Shop.PHONE, NORMAL));
        shop.setAlignment(Pos.CENTER);
        shop.setStyle("-fx-border-color: transparent transparent black transparent; -fx-border-width: 0 0 2 0; -fx-padding: 0 0 6 0;");
        return shop;
    }

    Region pageNumber(int number, int count) {
        return centred(Texts.tr("පිටුව") + " " + number + " / " + count, TINY);
    }

    Region turnOver() {
        return centred(Texts.tr("*** කරුණාකර පහත පිටුවට හැරෙන්න ***"), SMALL);
    }

    Region thanks() {
        VBox box = new VBox(MM, centred(Texts.tr("*** ස්තුතියි! නැවත පැමිණෙන්න ***"), SMALL), centred(date() + " | " + time(), TINY));
        box.setAlignment(Pos.CENTER);
        return box;
    }

    /** Texts side by side in a frame. */
    Region framed(double size, String... values) {
        HBox box = new HBox();
        for (String value : values) {
            if (!box.getChildren().isEmpty()) {
                box.getChildren().add(Ui.spacer());
            }
            box.getChildren().add(text(value, size));
        }
        box.setAlignment(Pos.CENTER);
        box.setStyle("-fx-border-color: black; -fx-padding: 5;");
        return box;
    }

    static GridPane table(double... percents) {
        GridPane table = new GridPane();
        for (double percent : percents) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(percent);
            table.getColumnConstraints().add(column);
        }
        return table;
    }

    /** Adds a row below the others. Long words wrap in the column for names; numbers get smaller until they fit. */
    void addRow(GridPane table, double size, int nameColumn, Pos position, String... values) {
        int row = table.getRowCount();
        for (int column = 0; column < values.length; column++) {
            double width = INNER * table.getColumnConstraints().get(column).getPercentWidth() / 100 - 8;
            Text text = text(values[column], size);
            if (column == nameColumn) {
                text.setWrappingWidth(width);
            } else {
                shrinkToFit(text, width);
            }
            StackPane cell = new StackPane(text);
            cell.setAlignment(column == nameColumn ? Pos.CENTER_LEFT : position);
            cell.setStyle(CELL);
            table.add(cell, column, row);
        }
    }

    private static void shrinkToFit(Text text, double width) {
        double actual = text.getLayoutBounds().getWidth();
        if (actual > width) {
            text.setFont(Font.font(text.getFont().getFamily(), FontWeight.BOLD, text.getFont().getSize() * width / actual));
        }
    }

    /** A line with its amount at the end. */
    Region amount(String title, String value, double size) {
        return new HBox(text(title, size), Ui.spacer(), text(value, size));
    }

    /** The amount to pay, between two thick lines. */
    Region toPay(String title, String value) {
        Region line = amount(title, value, LARGE);
        line.setStyle("-fx-border-color: black transparent black transparent; -fx-border-width: 2 0 2 0; -fx-padding: 6 4 6 4;");
        return line;
    }
}
