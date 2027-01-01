package lk.saralanka.desktop;

import com.google.gson.JsonObject;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.VBox;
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

    private static final int WIDTH = 1366;
    private static final int HEIGHT = 768;
    private static final int SCREEN_MILLIS = 900;
    private static final String CODE = "ABCD-EFGH-JKMN";
    private static final List<String> NOT_SCREENS = List.of("Logout", "EN", "සිං");

    private final List<String> problems = new CopyOnWriteArrayList<>();
    private final List<String> done = new CopyOnWriteArrayList<>();
    private Path folder;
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
            saveLine(session);
            connectSecond(api);
            onScreen(() -> picture(new LoginView(session, settings, () -> { }, () -> { }), "login"));
            onScreen(() -> picture(bill(), "bill"));
            openScreens(session, settings);
        } catch (Exception e) {
            problems.add(e.toString());
        }
        finish();
    }

    /** SQLite works: the line gets a local number. */
    private void saveLine(Session session) {
        JsonObject line = Json.object("client_key", "check-1", "supplier_code", "NIM", "customer_code", "KAM", "item_code", "CA", "item_name", "කැරට් Carrot",
            "weight", 12.3, "price_per_kg", 100, "total", 1230, "packs", 2);
        session.request("POST", "/sales/bulk-store", Json.object("lines", List.of(line)));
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
    private void openScreens(Session session, Settings settings) throws Exception {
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
                    && !NOT_SCREENS.contains(((Button) node).getText())) {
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
        AtomicInteger number = new AtomicInteger();
        for (int i = 0; i < actions.size(); i++) {
            if (!names.get(i).isEmpty() && !names.get(i).equals(Texts.tr("දින අවසාන ක්‍රියාවලිය"))) {
                Platform.runLater(actions.get(i));
                Thread.sleep(SCREEN_MILLIS);
                onScreen(() -> save(String.format("screen-%02d", number.incrementAndGet())));
            }
        }
        done.add("screens: " + number.get());
    }

    private void finish() {
        try {
            Files.writeString(folder.resolve("result.txt"), (problems.isEmpty() ? "PASSED" : "FAILED " + problems) + "\njava " + System.getProperty("java.version") + " "
                + System.getProperty("os.arch") + ", javafx " + System.getProperty("javafx.version") + ", " + System.getProperty("os.name") + "\nfont: " + Ui.fontFamily()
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

    private void show(Parent page) {
        DesktopApp.style(page);
        Scene scene = new Scene(page, WIDTH, HEIGHT);
        DesktopApp.addStyleSheet(scene);
        stage.setScene(scene);
        stage.show();
    }

    private Path picture(Parent page, String name) throws IOException {
        show(page);
        return save(name);
    }

    private Path save(String name) throws IOException {
        WritableImage shot = stage.getScene().snapshot(null);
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
