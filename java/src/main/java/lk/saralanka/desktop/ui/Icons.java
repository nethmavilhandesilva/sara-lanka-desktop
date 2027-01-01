package lk.saralanka.desktop.ui;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import lk.saralanka.desktop.Shop;

/** The small pictures of the website. They are files, because Windows 7 cannot draw such signs as text. */
final class Icons {

    private Icons() {
    }

    /** @param name for example "carrot" for the file icon-carrot.png */
    static ImageView get(String name, double size) {
        ImageView view = new ImageView(new Image(Shop.class.getResourceAsStream("icon-" + name + ".png")));
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setSmooth(true);
        return view;
    }
}
