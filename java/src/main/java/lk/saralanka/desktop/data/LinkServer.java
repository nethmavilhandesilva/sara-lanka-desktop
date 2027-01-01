package lk.saralanka.desktop.data;

import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Runs on the main computer and answers the second one over the shop's own network. Every message is encrypted with the
 * pairing code. A message that is recorded and sent again is refused: it must name this run of the program, and each
 * message has its own number that is accepted once.
 */
public class LinkServer implements AutoCloseable {

    public static final int PORT = 47816;
    static final String PATH = "/link";
    /** In the answer when the message was for an earlier run of this program; the second computer then sends it again. */
    static final String OTHER_RUN = "other_run";

    private static final Logger LOG = Logger.getLogger(LinkServer.class.getName());
    private static final Pattern STATION = Pattern.compile("pc-[a-z0-9-]{8,60}");
    private static final int LARGEST_MESSAGE = 32 * 1024 * 1024;

    private final HttpServer http;
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final LinkCipher cipher;
    private final BillingApi api;
    private final String run = UUID.randomUUID().toString();
    private final Set<String> numbers = Collections.synchronizedSet(new HashSet<>());

    /** @param api answers the requests; it stays open when this is closed */
    public LinkServer(String pairingCode, int port, BillingApi api) throws IOException {
        this.api = api;
        cipher = new LinkCipher(pairingCode);
        http = HttpServer.create(new InetSocketAddress(port), 0);
        http.createContext(PATH, this::answer);
        http.setExecutor(threads);
        http.start();
    }

    public int getPort() {
        return http.getAddress().getPort();
    }

    private void answer(HttpExchange exchange) throws IOException {
        try {
            byte[] received = exchange.getRequestBody().readNBytes(LARGEST_MESSAGE);
            LinkMessage message = LinkMessage.of(cipher.decrypt(received, "request"));
            String number = Json.textOrEmpty(message.getFields(), "number");
            byte[] answer = cipher.encrypt(answer(message, number).toBytes(), "answer " + number);
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
        } catch (LinkCipher.WrongCodeException e) {
            LOG.warning("Refused, wrong code: " + exchange.getRemoteAddress());
            exchange.sendResponseHeaders(403, -1);
        } catch (RuntimeException e) {
            LOG.log(Level.SEVERE, "Second computer", e);
            exchange.sendResponseHeaders(500, -1);
        } finally {
            exchange.close();
        }
    }

    private LinkMessage answer(LinkMessage message, String number) {
        JsonObject fields = message.getFields();
        String kind = Json.textOrEmpty(fields, "kind");
        if (kind.equals("hello")) {
            return new LinkMessage(Json.object("run", run), null);
        }
        if (!run.equals(Json.text(fields, "run"))) {
            return new LinkMessage(Json.object(OTHER_RUN, run), null);
        }
        if (number.isEmpty() || !numbers.add(number)) {
            throw new IllegalStateException("The same message came twice");
        }
        switch (kind) {
            case "status":
                return new LinkMessage(Json.object("local", api.localCount(), "unsent", api.unsentCount()), null);
            case "file":
                return toMessage(api.file(Json.text(fields, "address")));
            default:
                return toMessage(api.handle(toRequest(message)));
        }
    }

    private static ApiRequest toRequest(LinkMessage message) {
        JsonObject fields = message.getFields();
        String station = Json.textOrEmpty(fields, "station");
        if (!STATION.matcher(station).matches()) {
            throw new IllegalStateException("Not a station: " + station);
        }
        byte[] body = message.getBody().length == 0 ? null : message.getBody();
        return new ApiRequest(Json.text(fields, "method"), Json.text(fields, "address"), body, Json.text(fields, "type"), Json.text(fields, "token"), station,
            Json.isTrue(fields, "day_confirmed"));
    }

    private static LinkMessage toMessage(ApiResponse answer) {
        return new LinkMessage(Json.object("status", answer.getStatus(), "type", answer.getContentType()), answer.getBody());
    }

    @Override
    public void close() {
        http.stop(0);
        threads.shutdownNow();
    }
}
