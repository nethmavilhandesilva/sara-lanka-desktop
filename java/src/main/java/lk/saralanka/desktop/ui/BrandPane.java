package lk.saralanka.desktop.ui;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;

/** The green side of the login page, as on the website: the shop, and its crates of vegetables and fruit. */
class BrandPane extends VBox {

    private static final double WIDTH = 440;
    private static final double CRATE_WIDTH = 112;
    private static final int CRATES_IN_ROW = 3;

    BrandPane() {
        getStyleClass().add("brand-pane");
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        StackPane badge = new StackPane(Icons.get("basket", 36));
        badge.getStyleClass().add("brand-badge");
        HBox logo = new HBox(14, badge, new VBox(Ui.label(Shop.name(), "brand-name"), Ui.label(Texts.tr("එළවළු හා පළතුරු තොග වෙළෙන්දෝ"))));
        logo.setAlignment(Pos.CENTER_LEFT);

        TilePane crates = new TilePane(10, 10, crate("carrot", "කැරට්"), crate("tomato", "තක්කාලි"), crate("greens", "ගෝවා"),
            crate("banana", "කෙසෙල්"), crate("potato", "අර්තාපල්"), crate("pineapple", "අන්නාසි"));
        crates.setPrefColumns(CRATES_IN_ROW);
        HBox uses = new HBox(10, use("box", "තොග පාලනය"), use("scales", "බර හා මිල"), use("chart", "දෛනික වාර්තා"));
        HBox phone = new HBox(8, Icons.get("telephone", 16), Ui.label(Shop.PHONE, "brand-phone"));
        phone.setAlignment(Pos.CENTER_LEFT);

        Node space = Ui.spacer();
        VBox.setVgrow(space, Priority.ALWAYS);
        getChildren().addAll(logo, FormPage.wrapped(Texts.tr("තොග කළමනාකරණ පද්ධතිය"), "brand-headline"),
            FormPage.wrapped(Texts.tr("GRN, විකුණුම්, ගොවි ණය සහ දෛනික වාර්තා — සියල්ල එකම තැනකින්."), "brand-text"), crates, space, uses, phone);
    }

    private static VBox crate(String icon, String name) {
        HBox content = new HBox(-6, Icons.get(icon, 30), Icons.get(icon, 30), Icons.get(icon, 30));
        content.setAlignment(Pos.CENTER);
        Label label = Ui.label(Texts.tr(name), "crate-label");
        label.setMaxWidth(Double.MAX_VALUE);
        VBox crate = new VBox(6, content, label);
        crate.setPrefWidth(CRATE_WIDTH);
        crate.getStyleClass().add("crate");
        return crate;
    }

    private static VBox use(String icon, String text) {
        VBox box = new VBox(4, Icons.get(icon, 20), Ui.label(Texts.tr(text)));
        box.setPrefWidth(CRATE_WIDTH);
        box.getStyleClass().add("brand-use");
        return box;
    }
}
