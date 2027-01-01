package lk.saralanka.desktop.data;

import com.google.gson.JsonObject;

/** A request that is answered with an error status and a message for the cashier. */
public class ApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int status;
    private final transient JsonObject details;

    public ApiException(int status, String message) {
        this(status, message, null);
    }

    public ApiException(int status, String message, JsonObject details) {
        super(message);
        this.status = status;
        this.details = details;
    }

    public int getStatus() {
        return status;
    }

    public ApiResponse toResponse() {
        return ApiResponse.json(status, Json.merge(Json.object("message", getMessage(), "error", getMessage()), details));
    }
}
