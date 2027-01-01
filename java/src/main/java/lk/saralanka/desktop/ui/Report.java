package lk.saralanka.desktop.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The content of a report: headings and tables. The same content is shown, printed and saved as an Excel file.
 * A cell is a text, a whole number or an amount (double).
 */
class Report {

    enum Kind { HEADING, NOTE, TITLES, LINE, TOTAL }

    /** The columns of one table. */
    static final class Table {
        private static final int SHORTEST = 6;
        private static final int LONGEST = 34;

        private final int[] widths;
        private final boolean[] numeric;

        private Table(int columns) {
            widths = new int[columns];
            Arrays.fill(widths, SHORTEST);
            numeric = new boolean[columns];
        }

        private void measure(List<Object> cells) {
            for (int i = 0; i < cells.size(); i++) {
                widths[i] = Math.min(LONGEST, Math.max(widths[i], format(cells.get(i)).length() + 2));
                numeric[i] |= cells.get(i) instanceof Number;
            }
        }

        int getColumns() {
            return widths.length;
        }

        /** The part of the table's width this column takes, in percent. */
        double getPercent(int column) {
            return 100.0 * widths[column] / Arrays.stream(widths).sum();
        }

        /** Numbers stand at the right side of their column. */
        boolean isNumeric(int column) {
            return numeric[column];
        }
    }

    /** One row of the report. */
    static final class Row {
        private final Kind kind;
        private final Table table;
        private final List<Object> cells;
        private final String color;

        private Row(Kind kind, Table table, List<Object> cells, String color) {
            this.kind = kind;
            this.table = table;
            this.cells = cells;
            this.color = color;
        }

        Kind getKind() {
            return kind;
        }

        /** The table of the row; null for headings and notes. */
        Table getTable() {
            return table;
        }

        List<Object> getCells() {
            return cells;
        }

        String getText(int column) {
            return format(cells.get(column));
        }

        /** The background, or null. */
        String getColor() {
            return color;
        }
    }

    private final String name;
    private final String title;
    private final List<Row> rows = new ArrayList<>();
    private Table table;
    private Report excel;

    /** @param name for the Excel file and the printer, in English letters */
    Report(String name, String title) {
        this.name = name;
        this.title = title;
    }

    String getName() {
        return name;
    }

    String getTitle() {
        return title;
    }

    List<Row> getRows() {
        return Collections.unmodifiableList(rows);
    }

    /** Another arrangement for the Excel file, for reports with many small tables. */
    void setExcel(Report simpler) {
        excel = simpler;
    }

    /** Adds a line of text. */
    void addNote(String text) {
        if (text.trim().isEmpty()) {
            return;
        }
        rows.add(new Row(Kind.NOTE, null, List.of(text), null));
    }

    void addHeading(String text) {
        rows.add(new Row(Kind.HEADING, null, List.of(text), null));
    }

    /** Starts a table with these columns. */
    void startTable(String... titles) {
        table = new Table(titles.length);
        add(Kind.TITLES, null, Arrays.asList((Object[]) titles));
    }

    void addLine(Object... cells) {
        add(Kind.LINE, null, Arrays.asList(cells));
    }

    void addColoredLine(String color, Object... cells) {
        add(Kind.LINE, color, Arrays.asList(cells));
    }

    void addTotal(Object... cells) {
        add(Kind.TOTAL, null, Arrays.asList(cells));
    }

    private void add(Kind kind, String color, List<Object> cells) {
        List<Object> row = new ArrayList<>(cells);
        while (row.size() < table.getColumns()) {
            row.add("");
        }
        table.measure(row);
        rows.add(new Row(kind, table, row, color));
    }

    /** Amounts with two decimals, whole numbers without. */
    static String format(Object cell) {
        if (cell == null) {
            return "";
        }
        if (cell instanceof Double) {
            return Ui.money((Double) cell);
        }
        return cell.toString();
    }

    /** The rows for the Excel file. */
    List<List<Object>> toExcel() {
        if (excel != null) {
            return excel.toExcel();
        }
        List<List<Object>> sheet = new ArrayList<>();
        sheet.add(List.of(title));
        for (Row row : rows) {
            if (row.getKind() == Kind.HEADING) {
                sheet.add(List.of());
            }
            sheet.add(row.getCells());
        }
        return sheet;
    }
}
