package lk.saralanka.desktop.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Small helpers to read and write JSON. Missing fields and JSON null are treated the same. */
public final class Json {

    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    private Json() {
    }

    /** Creates an object from name, value, name, value, ... */
    public static JsonObject object(Object... namesAndValues) {
        JsonObject object = new JsonObject();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            object.add((String) namesAndValues[i], element(namesAndValues[i + 1]));
        }
        return object;
    }

    /** Converts a Java value (text, number, boolean, list, JSON or null) to JSON. */
    public static JsonElement element(Object value) {
        if (value == null) {
            return JsonNull.INSTANCE;
        }
        if (value instanceof JsonElement) {
            return (JsonElement) value;
        }
        if (value instanceof Number) {
            return new JsonPrimitive((Number) value);
        }
        if (value instanceof Boolean) {
            return new JsonPrimitive((Boolean) value);
        }
        if (value instanceof Iterable) {
            JsonArray array = new JsonArray();
            for (Object item : (Iterable<?>) value) {
                array.add(element(item));
            }
            return array;
        }
        return new JsonPrimitive(value.toString());
    }

    /** Parses JSON text. Returns null when the text is not valid JSON. */
    public static JsonElement parse(String text) {
        try {
            JsonElement parsed = JsonParser.parseString(text);
            // The parser accepts a plain word such as an HTML page as text; that is not an API answer
            return parsed.isJsonPrimitive() && parsed.getAsJsonPrimitive().isString() && !text.trim().startsWith("\"") ? null : parsed;
        } catch (JsonParseException e) {
            return null;
        }
    }

    public static String write(JsonElement element) {
        return GSON.toJson(element == null ? JsonNull.INSTANCE : element);
    }

    public static boolean isNull(JsonObject object, String field) {
        return object == null || !object.has(field) || object.get(field).isJsonNull();
    }

    /** Returns the field as text, or null. */
    public static String text(JsonObject object, String field) {
        if (isNull(object, field)) {
            return null;
        }
        JsonElement value = object.get(field);
        return value.isJsonPrimitive() ? value.getAsString() : write(value);
    }

    /** Returns the field as text, or an empty text. */
    public static String textOrEmpty(JsonObject object, String field) {
        String value = text(object, field);
        return value == null ? "" : value;
    }

    /** Returns the field as a number. Text such as "12.50" is accepted; anything else counts as 0. */
    public static double number(JsonObject object, String field) {
        return number(text(object, field));
    }

    public static double number(String value) {
        if (value == null) {
            return 0;
        }
        try {
            double number = Double.parseDouble(value.trim());
            return Double.isFinite(number) ? number : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static boolean isNumeric(JsonObject object, String field) {
        String value = text(object, field);
        if (value == null || value.trim().isEmpty() || object.get(field).getAsJsonPrimitive().isBoolean()) {
            return false;
        }
        try {
            return Double.isFinite(Double.parseDouble(value.trim()));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static int integer(JsonObject object, String field) {
        return (int) number(object, field);
    }

    public static long id(JsonObject object) {
        return (long) number(object, "id");
    }

    public static boolean isTrue(JsonObject object, String field) {
        return "true".equals(text(object, field));
    }

    /** Returns the field as an array; an empty array when it is missing. */
    public static JsonArray array(JsonObject object, String field) {
        return object != null && object.has(field) && object.get(field).isJsonArray() ? object.getAsJsonArray(field) : new JsonArray();
    }

    /** Returns the field as an object, or null. */
    public static JsonObject child(JsonObject object, String field) {
        return object != null && object.has(field) && object.get(field).isJsonObject() ? object.getAsJsonObject(field) : null;
    }

    public static List<JsonObject> objects(JsonArray array) {
        List<JsonObject> list = new ArrayList<>();
        for (JsonElement item : array) {
            if (item.isJsonObject()) {
                list.add(item.getAsJsonObject());
            }
        }
        return list;
    }

    public static List<JsonObject> objects(JsonObject object, String field) {
        return objects(array(object, field));
    }

    public static List<Long> ids(JsonArray array) {
        List<Long> ids = new ArrayList<>();
        for (JsonElement item : array) {
            if (!item.isJsonNull()) {
                ids.add((long) number(item.getAsString()));
            }
        }
        return ids;
    }

    /** Copies all fields of the second object into the first one and returns the first one. */
    public static JsonObject merge(JsonObject target, JsonObject changes) {
        if (changes != null) {
            changes.entrySet().forEach(entry -> target.add(entry.getKey(), entry.getValue()));
        }
        return target;
    }

    /** Codes are compared without spaces around them and without upper/lower case. */
    public static String code(JsonObject object, String field) {
        return code(text(object, field));
    }

    public static String code(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
