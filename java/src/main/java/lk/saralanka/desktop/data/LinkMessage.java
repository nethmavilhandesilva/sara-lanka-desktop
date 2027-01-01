package lk.saralanka.desktop.data;

import com.google.gson.JsonObject;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** What the two computers send each other: some fields as JSON and a body. */
final class LinkMessage {

    private final JsonObject fields;
    private final byte[] body;

    LinkMessage(JsonObject fields, byte[] body) {
        this.fields = fields;
        this.body = body == null ? new byte[0] : body;
    }

    JsonObject getFields() {
        return fields;
    }

    byte[] getBody() {
        return body;
    }

    /** The length of the JSON, the JSON, the body. */
    byte[] toBytes() {
        byte[] json = Json.write(fields).getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(Integer.BYTES + json.length + body.length).putInt(json.length).put(json).put(body).array();
    }

    static LinkMessage of(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        byte[] json = new byte[buffer.getInt()];
        buffer.get(json);
        byte[] body = new byte[buffer.remaining()];
        buffer.get(body);
        return new LinkMessage(Json.parse(new String(json, StandardCharsets.UTF_8)).getAsJsonObject(), body);
    }
}
