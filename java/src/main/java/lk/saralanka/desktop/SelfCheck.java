package lk.saralanka.desktop;

import com.google.gson.JsonObject;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Stage;
import lk.saralanka.desktop.data.ApiRequest;
import lk.saralanka.desktop.data.DataLock;
import lk.saralanka.desktop.data.Json;
import lk.saralanka.desktop.data.LinkServer;
import lk.saralanka.desktop.data.LocalApi;
import lk.saralanka.desktop.data.LocalDb;
import lk.saralanka.desktop.data.RemoteApi;
import lk.saralanka.desktop.ui.Bill;
import lk.saralanka.desktop.ui.LoginView;
import lk.saralanka.desktop.ui.MainView;
import lk.saralanka.desktop.ui.ThermalBill;
import lk.saralanka.desktop.ui.Ui;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Run by the build on every kind of computer with the installed program: saves a bill line in SQLite, connects two
 * computers, opens every screen with sample records and draws it to a picture. result.txt starts with PASSED when
 * nothing went wrong. It uses no real server.
 */
public class SelfCheck extends Application {

    private static final int HEIGHT = 768;
    private static final int NORMAL_WIDTH = 1366;
    private static final int SMALL_WIDTH = 1024;
    private static final int LINES = 40;
    /** How long a screen gets to read its records. The quick check before a small update sets it lower. */
    private static final int SCREEN_MILLIS = Integer.getInteger("check.millis", 900);
    private static final String CODE = "ABCD-EFGH-JKMN";
    private static final List<String> STRIPS = List.of("action-strip", "bill-form", "card", "panel-body", "top-bar", "bottom-bar", "info-row", "bill-list", "side-menu", "table-cell");
    private static final List<String> CONTROLS = List.of(".button", ".text-input", ".combo-box", ".label");
    private static final List<String> TITLES = List.of("field-label", "form-label", "strong-text", "master-title", "screen-title", "bill-list-title");
    /** Words that are the same in both languages; the last ones are sample records. */
    private static final List<String> INTERNATIONAL = List.of("SMS", "Excel", "EN", "API Token *", "Sender ID *", "Size: 3inch", "OK", "Check", "sample");
    private static final List<String> NOT_SCREENS = List.of("ඉවත් වන්න", "දින අවසාන ක්‍රියාවලිය");

    private final List<String> problems = new CopyOnWriteArrayList<>();
    private final List<String> done = new CopyOnWriteArrayList<>();
    private Path folder;
    private int width = NORMAL_WIDTH;
    private Stage stage;

    @Override
    public void start(Stage window) throws IOException {
        stage = window;
        folder = Files.createDirectories(Path.of(getParameters().getUnnamed().get(0)));
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> problems.add(error.toString()));
        Thread check = new Thread(this::check, "check");
        check.start();
    }

    private void check() {
        try (LocalDb db = new LocalDb(folder.resolve("check.sqlite"))) {
            DataLock lock = new DataLock();
            LocalApi api = new LocalApi(db, lock, new SampleServer(lock), count -> true);
            Settings settings = new Settings(folder.resolve("data"));
            Session session = new Session(api);
            JsonObject login = session.request("POST", "/login", new JsonObject()).getObject();
            session.logIn(Json.text(login, "token"), Json.child(login, "user"));
            saveLines(session);
            connectSecond(api);
            onScreen(() -> picture(new LoginView(session, settings, () -> { }, () -> { }), "login"));
            onScreen(() -> {
                show(bill()).getStylesheets().clear(); // printed without the look of the screens
                return save("bill");
            });
            openScreens(session, settings, "screen");
            width = SMALL_WIDTH;
            openScreens(session, settings, "small");
            Texts.setEnglish(true);
            openScreens(session, settings, "english");
        } catch (Exception e) {
            problems.add(e.toString());
        }
        finish();
    }

    /** SQLite works: a long bill gets its local numbers. */
    private void saveLines(Session session) {
        for (int i = 1; i <= LINES; i++) {
            JsonObject line = Json.object("client_key", "check-" + i, "supplier_code", "NIM", "customer_code", "KAM", "item_code", "CA",
                "item_name", i % 2 == 0 ? "කැරට් Carrot" : "නුවරඑළිය කැරට් පළමු පන්තිය", "weight", i + 0.125, "price_per_kg", 100, "total", 100 * i + 12.5, "packs", 2);
            session.request("POST", "/sales/bulk-store", Json.object("lines", List.of(line)));
        }
        done.add("lines in SQLite: " + session.getApi().localCount());
    }

    /** The encrypted connection between two computers works. */
    private void connectSecond(LocalApi api) throws IOException {
        try (LinkServer server = new LinkServer(CODE, 0, api)) {
            RemoteApi second = new RemoteApi(CODE, "127.0.0.1", server.getPort(), "pc-selfcheck1", count -> true, host -> { });
            if (!second.handle(ApiRequest.json("GET", "/settings", null, "sample")).isOk()) {
                problems.add("The second computer got no answer");
            }
            done.add("second computer: " + second.localCount());
        }
    }

    private <T> T onScreen(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get();
    }

    /** Opens everything that the top bar, the bottom bar and the main menu offer. */
    private void openScreens(Session session, Settings settings, String picture) throws Exception {
        MainView main = onScreen(() -> {
            MainView view = new MainView(session, settings, () -> { }, () -> { }, () -> { }, () -> { }, () -> { });
            show(view);
            view.start();
            return view;
        });
        List<Runnable> actions = new ArrayList<>();
        List<String> names = new ArrayList<>();
        onScreen(() -> {
            for (Node node : main.lookupAll(".button")) {
                if (node instanceof Button && node.getParent().getStyleClass().stream().anyMatch(name -> name.endsWith("-bar"))
                    && NOT_SCREENS.stream().map(Texts::tr).noneMatch(((Button) node).getText()::equals)) {
                    actions.add(((Button) node)::fire);
                    names.add(((Button) node).getText());
                }
            }
            for (Node node : main.lookupAll(".menu-button")) {
                if (node instanceof MenuButton && node.getStyleClass().contains("bar-button")) {
                    for (MenuItem item : ((MenuButton) node).getItems()) {
                        actions.add(item::fire);
                        names.add(Objects.toString(item.getText(), ""));
                    }
                }
            }
            return null;
        });
        checkMenu(main, picture);
        AtomicInteger number = new AtomicInteger();
        for (int i = 0; i < actions.size(); i++) {
            if (!names.get(i).isEmpty()) {
                Platform.runLater(actions.get(i));
                Thread.sleep(SCREEN_MILLIS);
                onScreen(() -> {
                    checkLayout(picture + " " + number.incrementAndGet());
                    return save(String.format("%s-%02d", picture, number.get()));
                });
            }
        }
        done.add(picture + ": " + number.get());
    }

    /** The opened main menu must be readable: bold black letters on white. */
    private void checkMenu(MainView main, String picture) throws Exception {
        MenuButton menu = onScreen(() -> {
            MenuButton button = main.lookupAll(".menu-button").stream().filter(node -> node.getStyleClass().contains("bar-button")).map(MenuButton.class::cast)
                .findFirst().orElseThrow();
            button.show();
            return button;
        });
        Thread.sleep(SCREEN_MILLIS);
        onScreen(() -> {
            Parent list = menu.getItems().get(0).getParentPopup().getScene().getRoot();
            for (Node node : list.lookupAll(".label")) {
                Labeled label = (Labeled) node;
                if (!label.getText().isEmpty() && !(isBold(label.getFont()) && (Color.BLACK.equals(label.getTextFill()) || label.getParent().isFocused()))) {
                    problems.add(picture + ": menu not readable: " + label.getText() + " " + label.getTextFill() + " " + label.getFont());
                }
            }
            save(list.getScene(), picture + "-menu");
            menu.hide();
            return null;
        });
    }

    /** No button or field may be outside the window, all letters must be bold, and in Sinhala no button or title may be only in English. */
    private void checkLayout(String screen) {
        Parent root = stage.getScene().getRoot();
        List<Node> nodes = new ArrayList<>();
        CONTROLS.forEach(control -> nodes.addAll(root.lookupAll(control)));
        if (nodes.isEmpty()) {
            problems.add(screen + ": nothing to check");
        }
        for (Node node : nodes) {
            Bounds place = node.localToScene(node.getLayoutBounds());
            if (isVisible(node) && isCutOff(node, place)) {
                problems.add(screen + ": outside the window: " + node);
            }
            if (node instanceof Labeled && !isBold(((Labeled) node).getFont())) {
                problems.add(screen + ": not in bold letters: " + ((Labeled) node).getText() + " " + ((Labeled) node).getFont());
            }
            boolean isOwnText = node instanceof Button || node.getStyleClass().stream().anyMatch(TITLES::contains);
            if (isOwnText && !Texts.isEnglish() && !isSinhala(((Labeled) node).getText())) {
                problems.add(screen + ": only in English: " + ((Labeled) node).getText());
            }
        }
    }

    private static boolean isBold(Font font) {
        return font.getFamily().equals(Ui.screenFont()) && font.getStyle().contains("Bold");
    }

    /** Outside the window, or outside the strip or bar it stands in. */
    private boolean isCutOff(Node node, Bounds place) {
        Node strip = node.getParent();
        while (strip != null && strip.getStyleClass().stream().noneMatch(STRIPS::contains)) {
            strip = strip.getParent();
        }
        double right = strip == null ? width : Math.min(width, strip.localToScene(strip.getLayoutBounds()).getMaxX());
        boolean isInTable = node.getParent() != null && node.getParent().getStyleClass().contains("table-cell");
        return !isInTable && place.getWidth() > 1 && place.getMaxX() > right + 1;
    }

    private static boolean isVisible(Node node) {
        return node == null || node.isVisible() && isVisible(node.getParent());
    }

    /** True for a text with Sinhala letters, without any words, or from the list of international words. */
    private static boolean isSinhala(String text) {
        return text == null || text.chars().anyMatch(letter -> letter >= 0x0D80 && letter <= 0x0DFF) || !text.matches(".*[A-Za-z]{2}.*")
            || INTERNATIONAL.contains(text);
    }

    private void finish() {
        try {
            Files.writeString(folder.resolve("result.txt"), (problems.isEmpty() ? "PASSED" : "FAILED " + problems) + "\njava " + System.getProperty("java.version") + " "
                + System.getProperty("os.arch") + ", javafx " + System.getProperty("javafx.version") + ", " + System.getProperty("os.name") + "\nfont: " + Ui.fontFamily() + ", screens: " + Ui.screenFont()
                + "\n" + String.join(", ", done) + "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            Platform.exit();
        }
    }

    private static Parent bill() {
        List<JsonObject> sales = List.of(
            Json.object("id", 1, "item_name", "කැරට්", "supplier_code", "NIM", "weight", 11.3, "price_per_kg", 100, "packs", 2),
            Json.object("id", 2, "item_name", "ශ්‍රී ක්‍රමය Beans", "supplier_code", "PER", "weight", 1211.25, "price_per_kg", 250.5, "packs", 12));
        VBox paper = new VBox();
        paper.getChildren().addAll(ThermalBill.layOut(new Bill("1024", "B-2-6", 5400, sales, false)));
        paper.setStyle("-fx-background-color: white; -fx-padding: 6;");
        paper.setMaxWidth(ThermalBill.WIDTH);
        return paper;
    }

    private Scene show(Parent page) {
        DesktopApp.style(page);
        Scene scene = new Scene(page, width, HEIGHT);
        DesktopApp.addStyleSheet(scene);
        stage.setScene(scene);
        stage.show();
        return scene;
    }

    private Path picture(Parent page, String name) throws IOException {
        show(page);
        return save(name);
    }

    private Path save(String name) throws IOException {
        return save(stage.getScene(), name);
    }

    private Path save(Scene scene, String name) throws IOException {
        WritableImage shot = scene.snapshot(null);
        PixelReader pixels = shot.getPixelReader();
        BufferedImage image = new BufferedImage((int) shot.getWidth(), (int) shot.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                image.setRGB(x, y, pixels.getArgb(x, y));
            }
        }
        Path file = folder.resolve(name + ".png");
        ImageIO.write(image, "png", file.toFile());
        return file;
    }
}
