package lk.saralanka.desktop.data;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The connection between the two computers, both ends in this test. */
class LinkTest {

    private static final String CODE = "ABCD-EFGH-JKMN";
    private static final String HERE = "127.0.0.1";

    private final FakeApi main = new FakeApi();
    private LinkServer server;

    /** Answers with what it was asked. */
    private static class FakeApi implements BillingApi {
        private int requests;

        @Override
        public ApiResponse handle(ApiRequest request) {
            requests++;
            if (request.getPath().equals("/sales/process-day") && !request.isDayConfirmed()) {
                return ApiResponse.json(409, Json.object("unprinted", 4));
            }
            return ApiResponse.ok(Json.object("method", request.getMethod(), "address", request.getPath() + request.getQuery(), "station", request.getStation(),
                "token", request.getToken(), "sent", Json.text(request.getJson(), "text")));
        }

        @Override
        public ApiResponse file(String path) {
            return new ApiResponse(200, new byte[] {1, 2, 3}, "image/png");
        }

        @Override
        public long localCount() {
            return 7;
        }

        @Override
        public long unsentCount() {
            return 2;
        }

        @Override
        public void close() {
            // Nothing to close
        }
    }

    @BeforeEach
    void startMainComputer() throws IOException {
        server = new LinkServer(CODE, 0, main);
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private RemoteApi second(String code, int port) {
        return new RemoteApi(code, HERE, port, "pc-11112222", count -> count == 4, host -> { });
    }

    @Test
    void passesRequestsOn() {
        RemoteApi second = second("abcd efgh jkmn", server.getPort());
        ApiResponse answer = second.handle(ApiRequest.json("POST", "/sales?x=1", Json.object("text", "කැරට්"), "secret"));
        assertEquals(Json.object("method", "POST", "address", "/sales?x=1", "station", "pc-11112222", "token", "secret", "sent", "කැරට්"), answer.getObject());
        assertEquals(7, second.localCount());
        assertEquals(2, second.unsentCount());
        assertArrayEquals(new byte[] {1, 2, 3}, second.file("/storage/a.png").getBody());
    }

    @Test
    void refusesAnotherCode() {
        assertEquals(503, second("ABCD-EFGH-JKMM", server.getPort()).handle(ApiRequest.json("GET", "/sales", null, "t")).getStatus());
        assertEquals(0, main.requests);
    }

    @Test
    void goesOnAfterTheMainComputerWasStartedAgain() throws IOException {
        int port = server.getPort();
        RemoteApi second = second(CODE, port);
        assertTrue(second.handle(ApiRequest.json("GET", "/sales", null, "t")).isOk());
        server.close();
        assertFalse(second.handle(ApiRequest.json("GET", "/sales", null, "t")).isOk());
        server = new LinkServer(CODE, port, main);
        assertTrue(second.handle(ApiRequest.json("GET", "/sales", null, "t")).isOk());
        assertEquals(2, main.requests);
    }

    @Test
    void asksBeforeTheDayProcess() {
        assertEquals("/sales/process-day", Json.text(second(CODE, server.getPort()).handle(ApiRequest.json("POST", "/sales/process-day", null, "t")).getObject(), "address"));
    }

    @Test
    void refusesARecordedMessage() throws Exception {
        LinkCipher cipher = new LinkCipher(CODE);
        LinkMessage hello = LinkMessage.of(cipher.decrypt(post(cipher.encrypt(new LinkMessage(Json.object("kind", "hello", "number", "1"), null).toBytes(), "request"))
            .body(), "answer 1"));
        byte[] message = cipher.encrypt(new LinkMessage(Json.object("kind", "request", "number", "2", "run", Json.text(hello.getFields(), "run"), "method", "GET",
            "address", "/sales", "station", "pc-11112222"), null).toBytes(), "request");
        assertEquals(200, post(message).statusCode());
        assertEquals(500, post(message).statusCode());
        assertEquals(1, main.requests);
    }

    private HttpResponse<byte[]> post(byte[] message) throws IOException, InterruptedException {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://" + HERE + ":" + server.getPort() + "/link"))
            .POST(HttpRequest.BodyPublishers.ofByteArray(message)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void makesCodesAndReadsOnlyItsOwnMessages() {
        assertTrue(LinkCipher.newCode().matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}"));
        LinkCipher cipher = new LinkCipher(CODE);
        byte[] secret = cipher.encrypt("Rs. 100".getBytes(StandardCharsets.UTF_8), "request");
        assertEquals("Rs. 100", new String(cipher.decrypt(secret, "request"), StandardCharsets.UTF_8));
        assertThrows(LinkCipher.WrongCodeException.class, () -> cipher.decrypt(secret, "answer 1"));
        secret[20] ^= 1;
        assertThrows(LinkCipher.WrongCodeException.class, () -> cipher.decrypt(secret, "request"));
    }
}
