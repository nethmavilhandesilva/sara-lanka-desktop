package lk.saralanka.desktop.data;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.LongPredicate;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Used on the second computer: the main computer answers all requests, see {@link LinkServer}. */
public class RemoteApi implements BillingApi {

    private static final Logger LOG = Logger.getLogger(RemoteApi.class.getName());
    private static final int CONFLICT = 409;
    private static final int CONNECT_MILLIS = 1500;
    private static final int SEARCHERS = 64;
    private static final int LAST_ADDRESS = 254;
    private static final long SEARCH_PAUSE_MILLIS = 30_000;
    private static final Duration HELLO_TIMEOUT = Duration.ofSeconds(6);
    /** Longer than the slowest request of the main computer. */
    private static final Duration TIMEOUT = Duration.ofSeconds(130);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).version(HttpClient.Version.HTTP_1_1).build();
    private final LinkCipher cipher;
    private final int port;
    private final String station;
    private final LongPredicate confirmDayProcess;
    private final Consumer<String> whenFound;
    private volatile String host;
    private volatile String run = "";
    private long lastSearch;

    /**
     * @param host              the address of the main computer when it is known, or an empty text
     * @param station           the name of this computer, "pc-..." ; it stays the same for ever
     * @param confirmDayProcess asked with the number of unprinted lines before the day process
     * @param whenFound         gets the address of the main computer when it is found
     */
    public RemoteApi(String pairingCode, String host, int port, String station, LongPredicate confirmDayProcess, Consumer<String> whenFound) {
        cipher = new LinkCipher(pairingCode);
        this.host = host;
        this.port = port;
        this.station = station;
        this.confirmDayProcess = confirmDayProcess;
        this.whenFound = whenFound;
    }

    // ------------------------------------------------------------------ requests

    @Override
    public ApiResponse handle(ApiRequest request) {
        ApiResponse answer = send(request, false);
        JsonObject data = answer.getStatus() == CONFLICT && request.is("POST", "/sales/process-day") ? answer.getObject() : new JsonObject();
        if (!data.has("unprinted")) {
            return answer;
        }
        if (confirmDayProcess.test((long) Json.number(data, "unprinted"))) {
            return send(request, true);
        }
        return new ApiException(CONFLICT, "Day process cancelled: hold (F5) or print the open bills first.", Json.object("success", false)).toResponse();
    }

    private ApiResponse send(ApiRequest request, boolean dayConfirmed) {
        JsonObject fields = Json.object("kind", "request", "method", request.getMethod(), "address", request.getPath() + request.getQuery(),
            "type", request.getContentType(), "token", request.getToken(), "station", station, "day_confirmed", dayConfirmed);
        return toResponse(fields, request.getBody());
    }

    @Override
    public ApiResponse file(String path) {
        return toResponse(Json.object("kind", "file", "address", path), null);
    }

    private ApiResponse toResponse(JsonObject fields, byte[] body) {
        try {
            LinkMessage answer = exchange(fields, body);
            return new ApiResponse(Json.integer(answer.getFields(), "status"), answer.getBody(), Json.textOrEmpty(answer.getFields(), "type"));
        } catch (IOException | LinkCipher.WrongCodeException e) {
            LOG.log(Level.WARNING, "Main computer: {0}", e.toString());
            searchAgain();
            return new ApiException(503, "ප්‍රධාන පරිගණකය සම්බන්ධ නොවේ. එය ක්‍රියාත්මකදැයි බලන්න. / The main computer does not answer. Check that it is on, "
                + "that the program is open there, and that both computers are on the same network.").toResponse();
        }
    }

    private JsonObject status() {
        try {
            return exchange(Json.object("kind", "status"), null).getFields();
        } catch (IOException | LinkCipher.WrongCodeException e) {
            throw new ApiException(503, "The main computer does not answer.");
        }
    }

    @Override
    public long localCount() {
        return (long) Json.number(status(), "local");
    }

    @Override
    public long unsentCount() {
        return (long) Json.number(status(), "unsent");
    }

    /** Sends a message. When the main computer was started again in the meantime, it is sent once more for the new run. */
    private LinkMessage exchange(JsonObject fields, byte[] body) throws IOException {
        if (host.isEmpty()) {
            throw new IOException("not found yet");
        }
        LinkMessage answer = post(host, Json.merge(fields, Json.object("run", run)), body, TIMEOUT);
        String newRun = Json.text(answer.getFields(), LinkServer.OTHER_RUN);
        if (newRun != null) {
            run = newRun;
            answer = post(host, Json.merge(fields, Json.object("run", run)), body, TIMEOUT);
        }
        return answer;
    }

    private LinkMessage post(String address, JsonObject fields, byte[] body, Duration timeout) throws IOException {
        String number = UUID.randomUUID().toString();
        byte[] message = cipher.encrypt(new LinkMessage(Json.merge(fields, Json.object("number", number)), body).toBytes(), "request");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + address + ":" + port + LinkServer.PATH)).timeout(timeout)
            .POST(HttpRequest.BodyPublishers.ofByteArray(message)).build();
        try {
            HttpResponse<byte[]> answer = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (answer.statusCode() != 200) {
                throw new IOException("status " + answer.statusCode());
            }
            return LinkMessage.of(cipher.decrypt(answer.body(), "answer " + number));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    // ------------------------------------------------------------------ search

    /** The address can change when the router is restarted: looked for again, at most every 30 seconds. */
    private synchronized void searchAgain() {
        if (System.currentTimeMillis() - lastSearch > SEARCH_PAUSE_MILLIS) {
            lastSearch = System.currentTimeMillis();
            Thread search = new Thread(this::find, "search");
            search.setDaemon(true);
            search.start();
        }
    }

    /** Looks for the main computer with this pairing code in the networks of this computer. Returns its address, or null. */
    public String find() {
        List<String> own = ownAddresses();
        Set<String> candidates = new LinkedHashSet<>();
        if (!host.isEmpty()) {
            candidates.add(host);
        }
        for (String address : own) {
            String network = address.substring(0, address.lastIndexOf('.') + 1);
            for (int i = 1; i <= LAST_ADDRESS; i++) {
                candidates.add(network + i);
            }
        }
        candidates.removeAll(own);
        return firstMainComputer(candidates);
    }

    private String firstMainComputer(Set<String> candidates) {
        ExecutorService searchers = Executors.newFixedThreadPool(SEARCHERS);
        try {
            List<Future<String>> answers = new ArrayList<>();
            candidates.forEach(address -> answers.add(searchers.submit(() -> isMainComputer(address) ? address : null)));
            for (Future<String> answer : answers) {
                String found = answer.get();
                if (found != null) {
                    host = found;
                    whenFound.accept(found);
                    return found;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            LOG.log(Level.WARNING, "Search", e);
        } finally {
            searchers.shutdownNow();
        }
        return null;
    }

    private boolean isMainComputer(String address) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), CONNECT_MILLIS);
        } catch (IOException e) {
            return false;
        }
        try {
            run = Objects.requireNonNull(Json.text(post(address, Json.object("kind", "hello"), null, HELLO_TIMEOUT).getFields(), "run"));
            return true;
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.INFO, "{0}: {1}", new Object[] {address, e});
            return false;
        }
    }

    /** The addresses of this computer in its networks, for example 192.168.1.20. */
    public static List<String> ownAddresses() {
        List<String> addresses = new ArrayList<>();
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (network.isUp() && !network.isLoopback()) {
                    for (InterfaceAddress address : network.getInterfaceAddresses()) {
                        InetAddress ip = address.getAddress();
                        if (ip instanceof Inet4Address) {
                            addresses.add(ip.getHostAddress());
                        }
                    }
                }
            }
        } catch (SocketException e) {
            LOG.log(Level.WARNING, "Networks", e);
        }
        return addresses;
    }

    @Override
    public void close() {
        // Nothing stays open
    }
}
