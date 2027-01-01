package lk.saralanka.desktop.data;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XlsxFileTest {

    @Test
    void writesNumbersAndTexts(@TempDir Path folder) throws IOException {
        Path file = folder.resolve("report.xlsx");
        XlsxFile.write(file, List.of(List.of("කැරට් & <Beans>", 12.5, 3), List.of()));
        try (ZipFile zip = new ZipFile(file.toFile())) {
            String sheet = new String(zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(sheet.contains("<row><c t=\"inlineStr\"><is><t xml:space=\"preserve\">කැරට් &amp; &lt;Beans&gt;</t></is></c><c><v>12.5</v></c><c><v>3</v></c></row>"));
            assertEquals(5, zip.size());
        }
    }
}
