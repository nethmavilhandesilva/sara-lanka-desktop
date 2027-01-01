package lk.saralanka.desktop.data;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** The body of a form with files, in the way a browser sends it (multipart/form-data). */
public class MultipartBody {

    private static final String LINE_END = "\r\n";

    private final String boundary = "SaraLanka" + UUID.randomUUID().toString().replace("-", "");
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

    public void addText(String name, String value) {
        addPart("name=\"" + name + "\"", value.getBytes(StandardCharsets.UTF_8));
    }

    public void addFile(String name, String fileName, byte[] content) {
        String safeName = fileName.replaceAll("[\"\\r\\n]", "_");
        addPart("name=\"" + name + "\"; filename=\"" + safeName + "\"" + LINE_END + "Content-Type: application/octet-stream", content);
    }

    private void addPart(String header, byte[] content) {
        write("--" + boundary + LINE_END + "Content-Disposition: form-data; " + header + LINE_END + LINE_END);
        bytes.write(content, 0, content.length);
        write(LINE_END);
    }

    private void write(String text) {
        byte[] encoded = text.getBytes(StandardCharsets.UTF_8);
        bytes.write(encoded, 0, encoded.length);
    }

    public String getContentType() {
        return "multipart/form-data; boundary=" + boundary;
    }

    /** The complete body. Nothing can be added afterwards. */
    public byte[] finish() {
        write("--" + boundary + "--" + LINE_END);
        return bytes.toByteArray();
    }
}
