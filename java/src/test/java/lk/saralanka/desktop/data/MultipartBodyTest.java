package lk.saralanka.desktop.data;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MultipartBodyTest {

    @Test
    void writesTextAndFilesLikeABrowser() {
        MultipartBody body = new MultipartBody();
        String boundary = body.getContentType().substring("multipart/form-data; boundary=".length());
        body.addText("name", "නිමල්");
        body.addFile("photo", "my \"face\".jpg", new byte[] {'J', 'P', 'G'});
        String expected = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\nනිමල්\r\n"
            + "--" + boundary + "\r\nContent-Disposition: form-data; name=\"photo\"; filename=\"my _face_.jpg\"\r\nContent-Type: application/octet-stream\r\n\r\nJPG\r\n"
            + "--" + boundary + "--\r\n";
        assertEquals(expected, new String(body.finish(), StandardCharsets.UTF_8));
    }
}
