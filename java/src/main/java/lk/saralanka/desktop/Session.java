package lk.saralanka.desktop;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import javafx.application.Platform;
import lk.saralanka.desktop.data.ApiException;
import lk.saralanka.desktop.data.ApiRequest;
import lk.saralanka.desktop.data.ApiResponse;
import lk.saralanka.desktop.data.BillingApi;
import lk.saralanka.desktop.data.Json;
import lk.saralanka.desktop.data.MultipartBody;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The logged-in cashier and the way the screens reach the data. */
public class Session {

    /** How often a request that is safe to repeat is sent when the connection fails. */
    public static final int FEW_TRIES = 3;
    /** For requests nobody waits for. */
    public static final int MANY_TRIES = 5;

    private static final long PAUSE_MILLIS = 1000;

    private final BillingApi api;
    private final ExecutorService threads = Executors.newCachedThreadPool(Session::daemon);
    /** Lines are saved one after the other, in the order they were typed. */
    private final ExecutorService saving = Executors.newSingleThreadExecutor(Session::daemon);
    /** Bills are printed one after the other. Entering the next bill does not wait for them. */
    private final ExecutorService printing = Executors.newSingleThreadExecutor(Session::daemon);
    private String token;
    private JsonObject user;

    public Session(BillingApi api) {
        this.api = api;
    }

    private static Thread daemon(Runnable work) {
        Thread thread = new Thread(work, "session");
        thread.setDaemon(true);
        return thread;
    }

    public void logIn(String newToken, JsonObject newUser) {
        token = newToken;
        user = newUser;
    }

    public void logOut() {
        token = null;
        user = null;
    }

    public boolean isAdmin() {
        return "Admin".equals(Json.text(user, "role"));
    }

    /** The name of the person who is logged in. */
    public String getUserName() {
        return Json.textOrEmpty(user, Json.textOrEmpty(user, "name").isEmpty() ? "user_id" : "name");
    }

    public BillingApi getApi() {
        return api;
    }

    /** Sends a request and waits for the answer. Not for the JavaFX thread. Throws ApiException when it is refused. */
    public ApiResponse request(String method, String address, JsonElement body) {
        return send(ApiRequest.json(method, address, body, token));
    }

    /** Sends a form with files in the same way. */
    public ApiResponse upload(String address, MultipartBody form) {
        return send(new ApiRequest("POST", address, form.finish(), form.getContentType(), token, ApiRequest.MAIN_STATION, false));
    }

    private ApiResponse send(ApiRequest request) {
        ApiResponse answer = api.handle(request);
        if (!answer.isOk()) {
            String message = answer.getMessage();
            throw new ApiException(answer.getStatus(), message == null ? "The server answered " + answer.getStatus() : message, answer.getObject());
        }
        return answer;
    }

    /** The same for a POST that is safe to send twice: tried again when the connection fails. Returns the answer's data. */
    public JsonObject requestWithRetry(String address, JsonObject body, int tries) {
        for (int attempt = 1; ; attempt++) {
            try {
                return request("POST", address, body).getObject();
            } catch (ApiException e) {
                boolean connectionProblem = e.getStatus() >= 502 && e.getStatus() <= 504;
                if (attempt >= tries || !connectionProblem) {
                    throw e;
                }
                pause(PAUSE_MILLIS * attempt);
            }
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Runs the work in the background, then one of the other two on the JavaFX thread. */
    public <T> void run(Supplier<T> work, Consumer<T> whenDone, Consumer<RuntimeException> whenFailed) {
        start(threads, work, whenDone, whenFailed);
    }

    /** The same for saving: after everything that is already being saved. */
    public <T> void save(Supplier<T> work, Consumer<T> whenDone, Consumer<RuntimeException> whenFailed) {
        start(saving, work, whenDone, whenFailed);
    }

    /** Runs the action on the JavaFX thread as soon as everything typed so far is saved. */
    public void afterSaving(Runnable action) {
        saving.execute(() -> Platform.runLater(action));
    }

    /** The same for printing: after the bills that are already being printed. */
    public <T> void print(Supplier<T> work, Consumer<T> whenDone, Consumer<RuntimeException> whenFailed) {
        start(printing, work, whenDone, whenFailed);
    }

    private static <T> void start(ExecutorService executor, Supplier<T> work, Consumer<T> whenDone, Consumer<RuntimeException> whenFailed) {
        executor.execute(() -> {
            try {
                T result = work.get();
                Platform.runLater(() -> whenDone.accept(result));
            } catch (RuntimeException e) {
                Platform.runLater(() -> whenFailed.accept(e));
            }
        });
    }

    public void close() {
        threads.shutdownNow();
        saving.shutdownNow();
        printing.shutdownNow();
    }
}
