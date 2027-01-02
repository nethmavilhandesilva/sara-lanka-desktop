package lk.saralanka.desktop;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Looks for a new version on GitHub every Monday, or on the next day the program is used, downloads it in the background and
 * installs it when the program is closed, so a cashier is never interrupted. The menu looks at any time. Works only in the
 * installed program, which knows its own folder.
 */
public class Updater {

    /** What the updater is doing. */
    public enum State { IDLE, CHECKING, DOWNLOADING, READY, FAILED }

    private static final Logger LOG = Logger.getLogger(Updater.class.getName());
    /** The list of releases as a file, written by the build on GitHub. */
    private static final String RELEASE_LIST = "https://github.com/nethmavilhandesilva/sara-lanka-desktop/releases/download/java-updates/releases.json";
    /** The same list from GitHub itself, which refuses it when many computers with one internet address ask. */
    private static final String RELEASES = "https://api.github.com/repos/nethmavilhandesilva/sara-lanka-desktop/releases?per_page=100";
    private static final int FIRST_CHECK_SECONDS = 20;
    private static final int CHECK_EVERY_SECONDS = 3600;
    /** The program's own jar, for programs with the same Java parts and libraries. */
    private static final String SMALL_FILE = "Sara-Lanka-Java-App-" + ownProperty("base", "0") + ".jar";
    private static final String LAST_CHECK = "last-check.txt";
    private static final int VERSION_PARTS = 3;

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(work -> {
        Thread thread = new Thread(work, "updater");
        thread.setDaemon(true);
        return thread;
    });
    private final Path folder;
    private final String version = ownVersion();
    /** The installed program, set by its launcher; null when it was started in another way. */
    private final String program = System.getProperty("jpackage.app-path");
    private volatile State state = State.IDLE;
    private volatile String newVersion = "";
    private volatile String problem = "";
    private final SmallUpdates smallUpdates;
    /** The whole program; null for a small update. */
    private Path installer;

    /** @param dataFolder the download is kept in it */
    public Updater(Path dataFolder) {
        folder = dataFolder.resolve("update");
        smallUpdates = new SmallUpdates(dataFolder);
    }

    static String ownVersion() {
        return ownProperty("version", "0.0.0");
    }

    private static String ownProperty(String name, String otherwise) {
        Properties properties = new Properties();
        try (InputStream file = Updater.class.getResourceAsStream("version.properties")) {
            properties.load(file);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "No version", e);
        }
        return properties.getProperty(name, otherwise);
    }

    public String getVersion() {
        return version;
    }

    public State getState() {
        return state;
    }

    public String getNewVersion() {
        return newVersion;
    }

    /** Why the last check failed. */
    public String getProblem() {
        return problem;
    }

    /** The program has started and shows its window: a small update is good. */
    public void started() throws IOException {
        smallUpdates.started(version);
    }

    /** @param whenReady runs on a background thread when a new version was found and downloaded */
    public void start(Runnable whenReady) {
        if (program != null) {
            timer.scheduleWithFixedDelay(() -> checkOnMonday(whenReady), FIRST_CHECK_SECONDS, CHECK_EVERY_SECONDS, TimeUnit.SECONDS);
        }
    }

    private void checkOnMonday(Runnable whenReady) {
        if (state != State.READY && isDue(lastCheck(), LocalDate.now())) {
            check();
            if (state == State.READY) {
                whenReady.run();
            }
        }
    }

    /** True on Mondays, and on the other days when nobody has looked since Monday. */
    static boolean isDue(LocalDate lastCheck, LocalDate today) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return today.equals(monday) || lastCheck.isBefore(monday) || lastCheck.isAfter(today);
    }

    /** The day on which this was the newest version. */
    private LocalDate lastCheck() {
        try {
            return LocalDate.parse(Files.readString(folder.resolve(LAST_CHECK)));
        } catch (IOException | DateTimeParseException e) {
            return LocalDate.MIN; // never
        }
    }

    private void saveLastCheck() throws IOException {
        Files.createDirectories(folder);
        Files.writeString(folder.resolve(LAST_CHECK), LocalDate.now().toString());
    }

    /** Looks now and then calls the action, on a background thread. */
    public void checkNow(Runnable whenDone) {
        timer.execute(() -> {
            check();
            whenDone.run();
        });
    }

    // ------------------------------------------------------------------ download

    private void check() {
        if (state == State.READY) {
            return;
        }
        state = State.CHECKING;
        try {
            JsonObject release = newest(getReleases());
            String found = release == null ? "" : versionOf(release);
            if (!isNewer(found, version)) {
                state = State.IDLE;
                saveLastCheck();
                return;
            }
            if (smallUpdates.isBroken(found)) {
                throw new IOException(Texts.tr("මෙම අනුවාදය මෙම පරිගණකයේ ආරම්භ නොවීය:") + " " + found);
            }
            JsonObject small = file(release, SMALL_FILE);
            JsonObject file = small != null ? small : file(release, fileName());
            if (file == null) {
                throw new IOException(fileName() + " is missing in version " + found);
            }
            newVersion = found;
            state = State.DOWNLOADING;
            byte[] data = download(Json.text(file, "browser_download_url"), Json.textOrEmpty(file, "digest"));
            if (small != null) {
                smallUpdates.save(found, data);
            } else {
                installer = Files.write(folder.resolve(fileName()), data);
            }
            state = State.READY;
            LOG.log(Level.INFO, "Version {0} is downloaded", found);
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Update", e);
            problem = Objects.toString(e.getMessage(), e.toString());
            state = State.FAILED;
        }
    }

    private static JsonObject file(JsonObject release, String name) {
        return Json.objects(release, "assets").stream().filter(asset -> name.equals(Json.text(asset, "name"))).findFirst().orElse(null);
    }

    /** The file of the release with the whole program for this computer. */
    static String fileName() {
        String system = System.getProperty("os.name");
        boolean isArm = "aarch64".equals(System.getProperty("os.arch"));
        if (system.startsWith("Windows")) {
            return "Sara-Lanka-Java-Windows-" + ("x86".equals(System.getProperty("os.arch")) ? "32bit" : "64bit") + ".msi";
        }
        return "Sara-Lanka-Java-Mac-" + (isArm ? "Apple-Silicon" : "Intel") + ".zip";
    }

    /** The release with the highest version number. Version 1.x is the old program; tests and drafts do not count. */
    static JsonObject newest(JsonElement releases) {
        JsonObject best = null;
        for (JsonObject release : Json.objects(releases.getAsJsonArray())) {
            boolean isFinished = !Json.isTrue(release, "draft") && !Json.isTrue(release, "prerelease");
            if (isFinished && versionOf(release).matches("[2-9]\\d*\\.\\d+\\.\\d+") && (best == null || isNewer(versionOf(release), versionOf(best)))) {
                best = release;
            }
        }
        return best;
    }

    private static String versionOf(JsonObject release) {
        return Json.textOrEmpty(release, "tag_name").replaceFirst("^v", "");
    }

    static boolean isNewer(String first, String second) {
        if (first.isEmpty()) {
            return false;
        }
        int[] a = Arrays.stream(first.split("\\.")).mapToInt(Integer::parseInt).toArray();
        int[] b = Arrays.stream(second.split("\\.")).mapToInt(Integer::parseInt).toArray();
        for (int i = 0; i < VERSION_PARTS; i++) {
            if (a[i] != b[i]) {
                return a[i] > b[i];
            }
        }
        return false;
    }

    private JsonElement getReleases() throws IOException {
        try {
            return getJson(RELEASE_LIST);
        } catch (IOException e) {
            LOG.log(Level.INFO, "No list of releases: {0}", e.getMessage());
            return getJson(RELEASES);
        }
    }

    private JsonElement getJson(String address) throws IOException {
        JsonElement answer = Json.parse(new String(get(address), StandardCharsets.UTF_8));
        if (answer == null) {
            throw new IOException("Unexpected answer from GitHub");
        }
        return answer;
    }

    private byte[] get(String address) throws IOException {
        try {
            HttpResponse<byte[]> answer = http.send(HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofMinutes(20)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
            if (answer.statusCode() != 200) {
                throw new IOException("GitHub answered " + answer.statusCode());
            }
            return answer.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    /** @param digest "sha256:..." as GitHub counted it; a damaged or exchanged file is not installed */
    private byte[] download(String address, String digest) throws IOException {
        byte[] data = get(address);
        if (!digest.equals("sha256:" + sha256(data))) {
            throw new IOException("The download is damaged.");
        }
        Files.createDirectories(folder);
        return data;
    }

    private static String sha256(byte[] data) {
        try {
            return String.format("%064x", new BigInteger(1, MessageDigest.getInstance("SHA-256").digest(data)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java has SHA-256
        }
    }

    // ------------------------------------------------------------------ installation

    /**
     * Starts the installation of a downloaded version. It waits until this program has ended. A small update needs no
     * installation: the next start uses it.
     *
     * @param opensAgain true to start the new version afterwards
     */
    public void install(boolean opensAgain) {
        if (state != State.READY) {
            return;
        }
        String id = String.valueOf(ProcessHandle.current().pid());
        try {
            if (installer == null) {
                if (opensAgain) {
                    Restart.afterExit();
                }
                return;
            }
            ProcessBuilder script = System.getProperty("os.name").startsWith("Windows") ? windowsScript(id, opensAgain) : macScript(id, opensAgain);
            script.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(folder.resolve("update.log").toFile())).start();
        } catch (IOException e) {
            LOG.log(Level.SEVERE, "The new version was not installed", e);
        }
    }

    private ProcessBuilder windowsScript(String id, boolean opensAgain) {
        String script = "Wait-Process -Id " + id + " -ErrorAction SilentlyContinue; "
            + "$setup = Start-Process msiexec -Wait -PassThru -ArgumentList '/i', " + quote("\"" + installer + "\"") + ", '/qn', '/norestart'; "
            + "'" + newVersion + ": ' + $setup.ExitCode; " + (opensAgain ? "Start-Process " + quote(program) : "");
        return new ProcessBuilder("powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", script);
    }

    /** As a PowerShell text. */
    private static String quote(String text) {
        return "'" + text.replace("'", "''") + "'";
    }

    /** Exchanges the app. The old one is put back if anything fails. $1 process, $2 zip, $3 app, $4 yes = open again. */
    private ProcessBuilder macScript(String id, boolean opensAgain) {
        String script = String.join("\n", List.of(
            "while kill -0 \"$1\" 2>/dev/null; do sleep 0.3; done",
            "new=\"$(dirname \"$2\")/new\"; old=\"$(dirname \"$2\")/old.app\"",
            "rm -rf \"$new\" \"$old\"",
            "if /usr/bin/ditto -xk \"$2\" \"$new\" && /usr/bin/codesign --verify --deep \"$new\"/*.app && mv \"$3\" \"$old\"; then",
            "  if /usr/bin/ditto \"$new\"/*.app \"$3\"; then echo installed; else echo failed; rm -rf \"$3\"; mv \"$old\" \"$3\"; fi",
            "fi",
            "rm -rf \"$new\" \"$old\" \"$2\"",
            "if [ \"$4\" = yes ]; then /usr/bin/open \"$3\"; fi"));
        // The program is <name>.app/Contents/MacOS/<name>
        String app = Path.of(program).getParent().getParent().getParent().toString();
        return new ProcessBuilder("/bin/sh", "-c", script, "update", id, installer.toString(), app, opensAgain ? "yes" : "no");
    }
}
