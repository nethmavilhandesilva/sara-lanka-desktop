package lk.saralanka.desktop.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;

/** The answer to an {@link ApiRequest}. */
public class ApiResponse {

    private static final String JSON_TYPE = "application/json";

    private final int status;
    private final byte[] body;
    private final String contentType;

    public ApiResponse(int status, byte[] body, String contentType) {
        this.status = status;
        this.body = body;
        this.contentType = contentType;
    }

    public static ApiResponse json(int status, JsonElement data) {
        return new ApiResponse(status, Json.write(data).getBytes(StandardCharsets.UTF_8), JSON_TYPE);
    }

    public static ApiResponse ok(JsonElement data) {
        return json(200, data);
    }

    public int getStatus() {
        return status;
    }

    public boolean isOk() {
        return status >= 200 && status < 300;
    }

    public byte[] getBody() {
        return body;
    }

    public String getContentType() {
        return contentType;
    }

    /** The answer as JSON, or null when it is something else. */
    public JsonElement getData() {
        return Json.parse(new String(body, StandardCharsets.UTF_8));
    }

    /** The answer as an object; an empty object when it is something else. */
    public JsonObject getObject() {
        JsonElement data = getData();
        return data != null && data.isJsonObject() ? data.getAsJsonObject() : new JsonObject();
    }

    /** The answer as a list; lists that are wrapped in a "data" field are unwrapped. */
    public JsonArray getArray() {
        JsonElement data = getData();
        return data != null && data.isJsonArray() ? data.getAsJsonArray() : Json.array(getObject(), "data");
    }

    /** The message of the server, or null. */
    public String getMessage() {
        String message = Json.text(getObject(), "message");
        return message != null ? message : Json.text(getObject(), "error");
    }
}
