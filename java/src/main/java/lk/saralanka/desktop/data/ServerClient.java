package lk.saralanka.desktop.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Sends requests to the hosted Laravel backend. */
public class ServerClient {

    /** For lists: entering bills goes on with the last copy when this takes longer. */
    public static final Duration READ_TIMEOUT = Duration.ofSeconds(12);
    public static final Duration LIST_TIMEOUT = Duration.ofSeconds(60);
    public static final Duration WRITE_TIMEOUT = Duration.ofSeconds(45);
    public static final Duration LONG_TIMEOUT = Duration.ofSeconds(120);

    private static final Logger LOG = Logger.getLogger(ServerClient.class.getName());

    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).version(HttpClient.Version.HTTP_1_1).build();
    private final String backendUrl;
    private final DataLock lock;

    public ServerClient(String backendUrl, DataLock lock) {
        this.backendUrl = backendUrl.replaceAll("/+$", "");
        this.lock = lock;
    }

    /**
     * Sends a JSON request.
     *
     * @param address path and query below /api
     * @param data    the JSON body, or null
     * @return the answer; its data is always JSON
     * @throws OfflineException when there is no answer
     */
    public ApiResponse send(String method, String address, JsonElement data, String token, Duration timeout) {
        byte[] body = data == null ? null : Json.write(data).getBytes(StandardCharsets.UTF_8);
        ApiResponse answer = request(method, "/api" + address, body, body == null ? null : "application/json", token, timeout);
        if (answer.getData() != null) {
            return answer;
        }
        // An HTML error page of the web host
        JsonObject message = Json.object("message", "Unexpected answer from the server");
        return ApiResponse.json(answer.isOk() ? 502 : answer.getStatus(), message);
    }

    /** Passes a request on as it is; the answer can also be a picture or a PDF. */
    public ApiResponse pass(ApiRequest request) {
        return request(request.getMethod(), "/api" + request.getPath() + request.getQuery(), request.getBody(), request.getContentType(),
            request.getToken(), LONG_TIMEOUT);
    }

    /** Reads a file of the backend, for example "/storage/photo.jpg". */
    public ApiResponse file(String path) {
        return request("GET", path, null, null, null, LIST_TIMEOUT);
    }

    /** Overridden by the tests to imitate a bad connection. */
    protected ApiResponse request(String method, String path, byte[] body, String contentType, String token, Duration timeout) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(backendUrl + path)).timeout(timeout).header("Accept", "application/json")
            .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return lock.unlocked(() -> execute(request.build()));
    }

    private ApiResponse execute(HttpRequest request) {
        try {
            HttpResponse<byte[]> answer = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            return new ApiResponse(answer.statusCode(), answer.body(), answer.headers().firstValue("Content-Type").orElse(""));
        } catch (IOException e) {
            LOG.log(Level.WARNING, "No answer: {0} {1}: {2}", new Object[] {request.method(), request.uri().getPath(), e});
            throw new OfflineException(isNeverSent(e));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OfflineException(false);
        }
    }

    /** True when the connection could not even be opened. */
    private static boolean isNeverSent(IOException error) {
        return error instanceof ConnectException || error instanceof HttpConnectTimeoutException
            || error.getCause() instanceof UnresolvedAddressException;
    }
}
