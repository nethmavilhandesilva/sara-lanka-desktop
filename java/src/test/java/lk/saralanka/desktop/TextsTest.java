package lk.saralanka.desktop;

import com.google.gson.JsonObject;
import lk.saralanka.desktop.data.Json;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Every Sinhala text in the code has its English words. */
class TextsTest {

    /** A text in quotes. The "+" after each "*" keeps the search from using much memory on long texts. */
    private static final Pattern TEXT = Pattern.compile("\"([^\"\\\\\n]*+(?:\\\\.[^\"\\\\\n]*+)*+)\"");
    private static final Pattern SINHALA = Pattern.compile("[\\u0D80-\\u0DFF]");
    /** Sample records, names and spoken words, and messages that are written in both languages. */
    private static final List<String> OTHER_FILES = List.of("SampleServer.java", "SelfCheck.java", "Shop.java", "SinhalaNumber.java", "BillAnnouncer.java",
        "LocalApi.java", "RemoteApi.java");
    private static final String LANGUAGE_BUTTON = "සිං";

    @Test
    void everySinhalaTextHasEnglishWords() throws IOException {
        JsonObject english;
        try (InputStream file = Texts.class.getResourceAsStream("english.json")) {
            english = Json.parse(new String(file.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        Set<String> missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).collect(Collectors.toList())) {
                if (!OTHER_FILES.contains(file.getFileName().toString())) {
                    Matcher matcher = TEXT.matcher(Files.readString(file).replaceAll("\"\\s*\\+\\s*\"", "")); // texts over two lines
                    while (matcher.find()) {
                        String text = matcher.group(1).replace("\\\"", "\"").trim();
                        if (SINHALA.matcher(text).find() && !english.has(text) && !text.equals(LANGUAGE_BUTTON)) {
                            missing.add(file.getFileName() + ": " + text);
                        }
                    }
                }
            }
        }
        assertEquals(Set.of(), missing);
    }
}
