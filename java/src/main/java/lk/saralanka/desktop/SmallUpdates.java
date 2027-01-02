package lk.saralanka.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The small updates of this computer. Java and the libraries never change between them, so only the program's own jar is
 * downloaded, and the installed program starts the newest one. A version that does not start is never used again.
 */
final class SmallUpdates {

    private static final String JAR = ".jar";
    /** Beside a jar while it has not started yet; contains how often it was tried. */
    private static final String TRIES = ".tries";
    private static final int MOST_TRIES = 2;
    /** The newest, and the one before for the case that the newest does not start. */
    private static final int JARS_KEPT = 2;

    private final Path folder;

    SmallUpdates(Path dataFolder) {
        folder = dataFolder.resolve("update").resolve("app");
    }

    /** The newest version that starts and is newer than the installed one, or null. Older ones are deleted. */
    String newest(String installed) throws IOException {
        if (!Files.isDirectory(folder)) {
            return null;
        }
        List<String> versions;
        try (Stream<Path> files = Files.list(folder)) {
            versions = files.map(file -> file.getFileName().toString()).filter(name -> name.matches("\\d+\\.\\d+\\.\\d+\\.jar"))
                .map(name -> name.substring(0, name.length() - JAR.length())).sorted(SmallUpdates::compare).collect(Collectors.toList());
        }
        Collections.reverse(versions);
        String best = null;
        int kept = 0;
        for (String version : versions) {
            if (!Updater.isNewer(version, installed) || kept == JARS_KEPT) {
                Files.deleteIfExists(jar(version));
                Files.deleteIfExists(tries(version));
            } else {
                kept++;
                if (best == null && !isBroken(version)) {
                    best = version;
                }
            }
        }
        return best;
    }

    private static int compare(String first, String second) {
        return Updater.isNewer(first, second) ? 1 : first.equals(second) ? 0 : -1;
    }

    Path jar(String version) {
        return folder.resolve(version + JAR);
    }

    private Path tries(String version) {
        return folder.resolve(version + TRIES);
    }

    void save(String version, byte[] data) throws IOException {
        Files.createDirectories(folder);
        Path part = Files.write(folder.resolve(version + ".part"), data);
        Files.move(part, jar(version), StandardCopyOption.REPLACE_EXISTING);
    }

    /** Before the start of a version. */
    void starting(String version) throws IOException {
        Files.writeString(tries(version), String.valueOf(countTries(version) + 1));
    }

    /** The version has started and shows its window. */
    void started(String version) throws IOException {
        Files.deleteIfExists(tries(version));
    }

    void setBroken(String version) throws IOException {
        Files.createDirectories(folder);
        Files.writeString(tries(version), String.valueOf(MOST_TRIES));
    }

    boolean isBroken(String version) {
        return countTries(version) >= MOST_TRIES;
    }

    private int countTries(String version) {
        try {
            return Files.exists(tries(version)) ? Integer.parseInt(Files.readString(tries(version)).trim()) : 0;
        } catch (IOException | NumberFormatException e) {
            return MOST_TRIES;
        }
    }
}
