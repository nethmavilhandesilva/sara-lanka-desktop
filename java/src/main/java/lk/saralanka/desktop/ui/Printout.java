package lk.saralanka.desktop.ui;

import javafx.scene.layout.Region;

import java.util.List;

/** A bill laid out for paper. */
class Printout {

    private final String name;
    private final double width;
    private final List<Region> parts;
    private final boolean partPerPage;

    /**
     * @param name        shown in the list of the printer
     * @param width       in pixels of 1/96 inch
     * @param parts       rows of a receipt, or whole pages
     * @param partPerPage true when every part is a page of its own
     */
    Printout(String name, double width, List<Region> parts, boolean partPerPage) {
        this.name = name;
        this.width = width;
        this.parts = parts;
        this.partPerPage = partPerPage;
    }

    String getName() {
        return name;
    }

    double getWidth() {
        return width;
    }

    List<Region> getParts() {
        return parts;
    }

    boolean isPartPerPage() {
        return partPerPage;
    }
}
