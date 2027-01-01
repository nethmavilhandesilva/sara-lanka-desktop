package lk.saralanka.desktop.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** One request of a screen, in the form of the Laravel API: method, path, query and JSON body. */
public class ApiRequest {

    /** The station name of the computer that has the SQLite file. */
    public static final String MAIN_STATION = "main";

    private final String method;
    private final String path;
    private final String query;
    private final byte[] body;
    private final String contentType;
    private final String token;
    private final String station;
    private final boolean dayConfirmed;

    /**
     * @param address      path with optional query, for example "/sales/changes?since=..."
     * @param body         the body, or null
     * @param token        the login token, or null before the login
     * @param station      the computer the request comes from
     * @param dayConfirmed the cashier of the second computer already confirmed the day process
     */
    public ApiRequest(String method, String address, byte[] body, String contentType, String token, String station, boolean dayConfirmed) {
        int question = address.indexOf('?');
        this.method = method;
        this.path = question < 0 ? address : address.substring(0, question);
        this.query = question < 0 ? "" : address.substring(question);
        this.body = body;
        this.contentType = contentType;
        this.token = token;
        this.station = station;
        this.dayConfirmed = dayConfirmed;
    }

    /** A JSON request from this computer. */
    public static ApiRequest json(String method, String address, JsonElement body, String token) {
        byte[] bytes = body == null ? null : Json.write(body).getBytes(StandardCharsets.UTF_8);
        return new ApiRequest(method, address, bytes, "application/json", token, MAIN_STATION, false);
    }

    public String getMethod() {
        return method;
    }

    public String getPath() {
        return path;
    }

    /** The query with its question mark, or an empty text. */
    public String getQuery() {
        return query;
    }

    public byte[] getBody() {
        return body;
    }

    public String getContentType() {
        return contentType;
    }

    public String getToken() {
        return token;
    }

    public String getStation() {
        return station;
    }

    public boolean isDayConfirmed() {
        return dayConfirmed;
    }

    public boolean is(String wantedMethod, String wantedPath) {
        return method.equals(wantedMethod) && path.equals(wantedPath);
    }

    /** The body as a JSON object; an empty object when there is no body. */
    public JsonObject getJson() {
        if (body == null || body.length == 0) {
            return new JsonObject();
        }
        JsonElement parsed = Json.parse(new String(body, StandardCharsets.UTF_8));
        if (parsed == null) {
            throw new ApiException(400, "The request is not valid JSON.");
        }
        return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
    }

    public Map<String, String> getParameters() {
        Map<String, String> parameters = new LinkedHashMap<>();
        if (query.length() > 1) {
            for (String part : query.substring(1).split("&")) {
                int equals = part.indexOf('=');
                if (equals > 0) {
                    parameters.put(decode(part.substring(0, equals)), decode(part.substring(equals + 1)));
                }
            }
        }
        return parameters;
    }

    public static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
