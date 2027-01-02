package lk.saralanka.desktop;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import lk.saralanka.desktop.data.BillingApi;
import lk.saralanka.desktop.data.DataLock;
import lk.saralanka.desktop.data.LinkCipher;
import lk.saralanka.desktop.data.LinkServer;
import lk.saralanka.desktop.data.LocalApi;
import lk.saralanka.desktop.data.LocalDb;
import lk.saralanka.desktop.data.RemoteApi;
import lk.saralanka.desktop.data.ServerClient;
import lk.saralanka.desktop.ui.LoginView;
import lk.saralanka.desktop.ui.MainView;
import lk.saralanka.desktop.ui.RegisterView;
import lk.saralanka.desktop.ui.SetupView;
import lk.saralanka.desktop.ui.ShareView;
import lk.saralanka.desktop.ui.Ui;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The program: opens the data, and shows the set-up, login and main pages in one window. */
public class DesktopApp extends Application {

    private static final Logger LOG = Logger.getLogger("lk.saralanka.desktop");
    private static final String TITLE = "Sara Lanka Desktop";
    private static final int LOG_BYTES = 2_000_000;
    private static final int BACKUPS_KEPT = 7;
    private static final String SECOND = "second";

    private Settings settings;
    private Stage window;
    private Scene scene;
    private Session session;
    private MainView mainView;
    private Updater updater;
    /** Runs while a second computer can connect; null when the connection is off. */
    private LinkServer link;
    private final StayAwake stayAwake = new StayAwake();
    private boolean opensAgain;
    /** Held while the program runs, so it is not started twice: two copies would share one SQLite file. */
    private FileChannel lockFile;

    @Override
    public void start(Stage stage) throws IOException {
        window = stage;
        settings = new Settings(Settings.defaultFolder());
        updater = new Updater(settings.getFolder());
        if (!isOnlyCopy()) {
            updater.started(); // the version is good, only not needed
            Platform.exit();
            return;
        }
        writeLogTo(settings.getFolder());
        LOG.log(Level.INFO, "Version {0} is running", updater.getVersion());
        OldProgram.takeOver(settings, Settings.oldFolder());
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> LOG.log(Level.SEVERE, "Unexpected problem", error));
        Texts.setEnglish("en".equals(settings.get(Settings.LANGUAGE, "si")));
        scene = new Scene(new Label(), 1366, 768);
        addStyleSheet(scene);
        window.setScene(scene);
        window.setTitle(TITLE);
        window.getIcons().add(new Image(DesktopApp.class.getResourceAsStream("icon.png")));
        window.setMaximized(true);
        openData();
        window.show();
        updater.started();
        updater.start(() -> Platform.runLater(this::updateAtLogin));
    }

    private boolean isOnlyCopy() throws IOException {
        lockFile = FileChannel.open(settings.getFolder().resolve("running.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock lock = lockFile.tryLock();
            return lock != null;
        } catch (OverlappingFileLockException e) {
            return false;
        }
    }

    private static void writeLogTo(Path folder) throws IOException {
        FileHandler file = new FileHandler(folder.resolve("desktop-%g.log").toString(), LOG_BYTES, 2, true);
        file.setFormatter(new SimpleFormatter());
        file.setEncoding("UTF-8");
        LOG.addHandler(file);
    }

    static void addStyleSheet(Scene scene) {
        scene.getStylesheets().add(DesktopApp.class.getResource("style.css").toExternalForm());
    }

    static void style(Parent page) {
        page.setStyle("-fx-font-family: '" + Ui.screenFont() + "';");
    }

    private void show(Parent page) {
        style(page);
        scene.setRoot(page);
    }

    // ------------------------------------------------------------------ pages

    private boolean isSecond() {
        return SECOND.equals(settings.get(Settings.ROLE, ""));
    }

    private void openData() {
        closeData();
        if (isSecond()) {
            session = new Session(new RemoteApi(settings.get(Settings.JOIN_CODE, ""), settings.get(Settings.MAIN_HOST, ""), LinkServer.PORT,
                settings.get(Settings.STATION, ""), this::confirmDayProcess, host -> Platform.runLater(() -> settings.set(Settings.MAIN_HOST, host))));
            showLogin();
            return;
        }
        String backendUrl = settings.get(Settings.BACKEND_URL, "");
        if (backendUrl.isEmpty()) {
            showSetup();
            return;
        }
        session = new Session(openServer(backendUrl));
        showLogin();
        if (Boolean.parseBoolean(settings.get(Settings.SHARING, "false"))) {
            try {
                startLink();
            } catch (IOException e) {
                LOG.log(Level.SEVERE, "The second computer cannot connect", e);
                Platform.runLater(() -> Ui.message(window, Texts.tr("දෙවන පරිගණකයට සම්බන්ධ විය නොහැක.") + "\n\n" + e.getMessage()));
            }
        }
    }

    private void showSetup() {
        closeMainView();
        show(new SetupView(isSecond() ? "" : settings.get(Settings.BACKEND_URL, ""), url -> {
            settings.set(Settings.ROLE, null);
            settings.set(Settings.BACKEND_URL, url);
            openData();
        }, this::join, this::openData));
    }

    private void showLogin() {
        closeMainView();
        session.logOut();
        LoginView login = new LoginView(session, settings, this::showMain, this::showRegister);
        show(login);
        updateAtLogin();
        Platform.runLater(login::start);
    }

    private void showRegister() {
        RegisterView register = new RegisterView(session, this::showLogin);
        show(register);
        Platform.runLater(register::start);
    }

    private void showMain() {
        closeMainView();
        mainView = new MainView(session, settings, this::showLogin, this::showMain, this::showSetup,
            isSecond() ? null : this::showShare, this::update);
        show(mainView);
        mainView.start();
    }

    // ------------------------------------------------------------------ two cashiers

    private void showShare() {
        closeMainView();
        show(new ShareView(new ShareView.Sharing() {
            @Override
            public boolean isOn() {
                return link != null;
            }

            @Override
            public String getCode() {
                return settings.get(Settings.SHARE_CODE, "");
            }

            @Override
            public void set(boolean on) throws IOException {
                if (on) {
                    startLink();
                } else {
                    stopLink();
                }
                settings.set(Settings.SHARING, String.valueOf(on));
            }
        }, this::showMain));
    }

    private void startLink() throws IOException {
        if (settings.get(Settings.SHARE_CODE, "").isEmpty()) {
            settings.set(Settings.SHARE_CODE, LinkCipher.newCode());
        }
        link = new LinkServer(settings.get(Settings.SHARE_CODE, ""), LinkServer.PORT, session.getApi());
        stayAwake.start(); // the second cashier needs this computer
    }

    private void stopLink() {
        stayAwake.stop();
        if (link != null) {
            link.close();
            link = null;
        }
    }

    /** Makes this the second computer. Returns what went wrong, or null. Runs in the background. */
    private String join(String pairingCode, String address) {
        // Bills typed here before would no longer be shown anywhere
        long waiting = session == null || isSecond() ? 0 : session.getApi().unsentCount();
        if (waiting > 0) {
            return Texts.tr("මෙම පරිගණකයේ පමණක් ඇති පේළි තිබේ. පළමුව ඒවා රඳවන්න (F5), මුද්‍රණය කරන්න හෝ මකන්න:") + " " + waiting;
        }
        String station = settings.get(Settings.STATION, "pc-" + UUID.randomUUID());
        String host = new RemoteApi(pairingCode, address, LinkServer.PORT, station, count -> false, found -> { }).find();
        if (host == null) {
            return Texts.tr("ප්‍රධාන පරිගණකය හමු නොවීය. කේතය, එහි සම්බන්ධතාවය සක්‍රිය බව, Windows Firewall අවසර දී ඇති බව සහ පරිගණක දෙකම එකම ජාලයේ ඇති බව පරීක්ෂා කරන්න.");
        }
        settings.set(Settings.STATION, station);
        settings.set(Settings.JOIN_CODE, pairingCode);
        settings.set(Settings.MAIN_HOST, host);
        settings.set(Settings.SHARING, null);
        settings.set(Settings.ROLE, SECOND);
        return null;
    }

    // ------------------------------------------------------------------ new versions

    /** From the menu: looks, downloads and starts the new version, without more questions. */
    private void update() {
        Alert wait = Ui.waiting(window, Texts.tr("නව අනුවාදයක් සොයමින් සහ බාගත කරමින්... වැඩසටහන ස්වයංක්‍රීයව නැවත ආරම්භ වේ.")
            + "\n" + Texts.tr("මුද්‍රණය නොකළ බිල්පත් එලෙසම පවතී."));
        wait.show();
        updater.checkNow(() -> Platform.runLater(() -> {
            boolean isWaiting = wait.isShowing();
            wait.close();
            if (!isWaiting) {
                return; // the user went on working: a downloaded version is installed when the program is closed
            }
            if (updater.getState() == Updater.State.READY) {
                restart();
            } else if (updater.getState() == Updater.State.FAILED) {
                Ui.message(window, Texts.tr("නව අනුවාදය බාගත කළ නොහැකි විය.") + "\n" + updater.getProblem());
            } else {
                Ui.message(window, Texts.tr("ඔබ සතුව ඇත්තේ නවතම අනුවාදයයි:") + " " + updater.getVersion());
            }
        }));
    }

    /** At the login page nobody is working, so a downloaded version is installed at once. */
    private void updateAtLogin() {
        if (updater.getState() == Updater.State.READY && scene.getRoot() instanceof LoginView) {
            restart();
        }
    }

    private void restart() {
        opensAgain = true;
        Platform.exit();
    }

    private void closeMainView() {
        if (mainView != null) {
            mainView.close();
            mainView = null;
        }
    }

    // ------------------------------------------------------------------ data

    /** Every server has its own SQLite file, so bills can never go to another shop's database. */
    private BillingApi openServer(String backendUrl) {
        String name = backendUrl.replaceFirst("^https?://", "").replaceAll("[^A-Za-z0-9]+", "-").replaceAll("^-|-$", "").toLowerCase(Locale.ROOT);
        LocalDb db = new LocalDb(settings.getFolder().resolve("local-records-" + name + ".sqlite"));
        backUp(db, name);
        DataLock lock = new DataLock();
        return new LocalApi(db, lock, new ServerClient(backendUrl, lock), this::confirmDayProcess);
    }

    /** One copy a day; the last seven are kept. */
    private void backUp(LocalDb db, String name) {
        Path folder = settings.getFolder().resolve("backups");
        try {
            Files.createDirectories(folder);
            Path file = folder.resolve(name + "-" + LocalDate.now() + ".sqlite");
            if (!Files.exists(file)) {
                db.backupTo(file);
            }
            List<Path> copies;
            try (Stream<Path> files = Files.list(folder)) {
                copies = files.filter(copy -> copy.getFileName().toString().startsWith(name + "-")).sorted().collect(Collectors.toList());
            }
            for (Path old : copies.subList(0, Math.max(0, copies.size() - BACKUPS_KEPT))) {
                Files.delete(old);
            }
        } catch (IOException | LocalDb.DatabaseException e) {
            LOG.log(Level.SEVERE, "Backup failed", e);
        }
    }

    /** Called from a background thread before the day process, when lines are only in SQLite. */
    private boolean confirmDayProcess(long count) {
        CompletableFuture<Boolean> answer = new CompletableFuture<>();
        Platform.runLater(() -> answer.complete(Ui.confirm(window, Texts.tr("මෙම පරිගණකයේ පමණක් ඇති පේළි:") + " " + count + "\n\n"
            + Texts.tr("ඒවා මෙම දවසේ වාර්තාවට ඇතුළත් නොවේ. පළමුව විවෘත බිල්පත් රඳවන්න (F5), නැතහොත් ඊළඟ දවසට තබා ඉදිරියට යන්න."))));
        return answer.join();
    }

    private void closeData() {
        closeMainView();
        stopLink();
        if (session != null) {
            session.close();
            session.getApi().close();
            session = null;
        }
    }

    @Override
    public void stop() throws IOException {
        closeData();
        if (lockFile != null) {
            lockFile.close();
        }
        updater.install(opensAgain);
    }
}
