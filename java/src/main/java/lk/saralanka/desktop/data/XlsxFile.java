package lk.saralanka.desktop.data;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Writes a table to an Excel file with one sheet. An .xlsx file is a ZIP file with a few XML files in it. */
public final class XlsxFile {

    private static final String HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";
    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String RELATIONS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PACKAGE = "http://schemas.openxmlformats.org/package/2006/";
    private static final String TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.";

    private static final String CONTENT_TYPES = HEADER + "<Types xmlns=\"" + PACKAGE + "content-types\">"
        + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
        + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + TYPE + "sheet.main+xml\"/>"
        + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"" + TYPE + "worksheet+xml\"/></Types>";
    private static final String ROOT = relation("officeDocument", "xl/workbook.xml");
    private static final String WORKBOOK = HEADER + "<workbook xmlns=\"" + MAIN + "\" xmlns:r=\"" + RELATIONS + "\">"
        + "<sheets><sheet name=\"Report\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";
    private static final String WORKBOOK_RELATIONS = relation("worksheet", "worksheets/sheet1.xml");

    private XlsxFile() {
    }

    private static String relation(String type, String target) {
        return HEADER + "<Relationships xmlns=\"" + PACKAGE + "relationships\"><Relationship Id=\"rId1\" Type=\"" + RELATIONS + "/" + type
            + "\" Target=\"" + target + "\"/></Relationships>";
    }

    /** @param rows the cells of every row: numbers, texts or null */
    public static void write(Path file, List<List<Object>> rows) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            add(zip, "[Content_Types].xml", CONTENT_TYPES);
            add(zip, "_rels/.rels", ROOT);
            add(zip, "xl/workbook.xml", WORKBOOK);
            add(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELATIONS);
            add(zip, "xl/worksheets/sheet1.xml", sheet(rows));
        }
    }

    private static void add(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String sheet(List<List<Object>> rows) {
        StringBuilder xml = new StringBuilder(HEADER).append("<worksheet xmlns=\"").append(MAIN).append("\"><sheetData>");
        for (List<Object> row : rows) {
            xml.append("<row>");
            row.forEach(cell -> xml.append(cell(cell)));
            xml.append("</row>");
        }
        return xml.append("</sheetData></worksheet>").toString();
    }

    private static String cell(Object value) {
        if (value == null || value.toString().isEmpty()) {
            return "<c/>";
        }
        return value instanceof Number ? "<c><v>" + value + "</v></c>"
            : "<c t=\"inlineStr\"><is><t xml:space=\"preserve\">" + escape(value.toString()) + "</t></is></c>";
    }

    private static String escape(String text) {
        return text.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
