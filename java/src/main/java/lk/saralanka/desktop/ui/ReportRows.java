package lk.saralanka.desktop.ui;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Shop;

import java.util.ArrayList;
import java.util.List;

/** Draws the rows of a report, on the screen and on paper. */
class ReportRows {

    /** A4 without its margins, in pixels of 1/96 inch. */
    private static final double PAPER_WIDTH = 700;
    private static final double PAPER_FONT = 12;

    private final double width;
    private final double fontSize;
    private final String font;

    ReportRows(double width, double fontSize, String font) {
        this.width = width;
        this.fontSize = fontSize;
        this.font = font;
    }

    /** The report for the printer: the shop's name, the title and all rows. */
    static Printout layOut(Report report) {
        ReportRows paper = new ReportRows(PAPER_WIDTH, PAPER_FONT, Ui.fontFamily());
        List<Region> parts = new ArrayList<>();
        parts.add(paper.head(report));
        report.getRows().forEach(row -> parts.add(paper.draw(row)));
        return new Printout(report.getName(), PAPER_WIDTH, parts, false);
    }

    private Region head(Report report) {
        VBox head = new VBox(4, text(Shop.name(), fontSize * 1.7, true), text(report.getTitle(), fontSize * 1.3, true));
        head.setAlignment(Pos.CENTER);
        head.setPrefWidth(width);
        head.setStyle("-fx-padding: 10 0 10 0;");
        return head;
    }

    private Label text(String value, double size, boolean isBold) {
        Label label = new Label(value);
        label.setWrapText(true);
        label.setStyle("-fx-text-fill: black; -fx-font-family: '" + font + "'; -fx-font-size: " + size + "px;"
            + (isBold ? " -fx-font-weight: bold;" : ""));
        return label;
    }

    Region draw(Report.Row row) {
        if (row.getTable() != null) {
            return tableRow(row);
        }
        boolean isHeading = row.getKind() == Report.Kind.HEADING;
        StackPane pane = new StackPane(text(row.getText(0), isHeading ? fontSize * 1.15 : fontSize, isHeading));
        pane.setAlignment(Pos.CENTER_LEFT);
        pane.setPrefWidth(width);
        pane.setMaxWidth(width);
        pane.setStyle("-fx-padding: " + (isHeading ? "12 4 4 4;" : "2 4 2 4;"));
        return pane;
    }

    private Region tableRow(Report.Row row) {
        GridPane grid = new GridPane();
        boolean isLine = row.getKind() == Report.Kind.LINE;
        for (int column = 0; column < row.getTable().getColumns(); column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(row.getTable().getPercent(column));
            grid.getColumnConstraints().add(constraints);
            StackPane cell = new StackPane(text(row.getText(column), fontSize, !isLine));
            cell.setAlignment(row.getTable().isNumeric(column) ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
            cell.setStyle("-fx-padding: 4 6 4 6;");
            grid.add(cell, column, 0);
        }
        grid.setMinWidth(width);
        grid.setMaxWidth(width);
        grid.setPrefWidth(width);
        grid.setStyle(frame(row));
        return grid;
    }

    private static String frame(Report.Row row) {
        switch (row.getKind()) {
            case TITLES:
                return "-fx-background-color: #e5e7eb; -fx-border-color: black; -fx-border-width: 1 0 1 0;";
            case TOTAL:
                return "-fx-border-color: black; -fx-border-width: 1 0 2 0;";
            default:
                String background = row.getColor() == null ? "" : "-fx-background-color: " + row.getColor() + "; ";
                return background + "-fx-border-color: #c4c9d1; -fx-border-width: 0 0 0.5 0;";
        }
    }
}
