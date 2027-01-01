package lk.saralanka.desktop.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Changes of held bills that the server does not have yet. They are sent in order, also after the internet was away. */
public class Outbox {

    private static final Logger LOG = Logger.getLogger(Outbox.class.getName());
    private static final Set<Integer> REFUSED = Set.of(400, 404, 405, 422);
    private static final int MAX_TRIES = 10;

    private final LocalDb db;
    private final ServerClient server;
    private final DataLock lock;
    private final BackgroundJobs jobs;
    private final ReentrantLock sending = new ReentrantLock(true);
    private final AtomicBoolean waiting = new AtomicBoolean();
    /** Hosted ids deleted from here -> time. The server's next list can still have them. */
    private final Map<Long, Long> deleted = new HashMap<>();

    public Outbox(LocalDb db, ServerClient server, DataLock lock, BackgroundJobs jobs) {
        this.db = db;
        this.server = server;
        this.lock = lock;
        this.jobs = jobs;
    }

    /** @param ids the hosted records this change is about */
    public void add(String method, String path, JsonObject body, Collection<Long> ids) {
        db.run("INSERT INTO outbox(method, path, body, ids) VALUES (?, ?, ?, ?)", method, path, Json.write(body), Json.write(Json.element(ids)));
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    public long size() {
        return db.count("SELECT count(*) AS n FROM outbox");
    }

    /** Hosted ids with a waiting change. */
    public Set<Long> waitingIds() {
        return ids(db.all("SELECT ids FROM outbox"));
    }

    private static Set<Long> ids(List<JsonObject> changes) {
        Set<Long> ids = new HashSet<>();
        for (JsonObject change : changes) {
            JsonElement list = Json.parse(Json.isNull(change, "ids") ? "[]" : Json.text(change, "ids"));
            ids.addAll(Json.ids(list != null && list.isJsonArray() ? list.getAsJsonArray() : new JsonArray()));
        }
        return ids;
    }

    /** Hosted ids that are waiting to be deleted, or were deleted a moment ago. */
    public Set<Long> deletedIds(long forMillis) {
        deleted.values().removeIf(at -> System.currentTimeMillis() - at >= forMillis);
        Set<Long> ids = ids(db.all("SELECT ids FROM outbox WHERE method = 'DELETE'"));
        ids.addAll(deleted.keySet());
        return ids;
    }

    /** Sends the waiting changes without letting the cashier wait. */
    public void sendInBackground(String token) {
        if (isEmpty() || !waiting.compareAndSet(false, true)) {
            return;
        }
        jobs.start(() -> {
            waiting.set(false);
            send(token);
        });
    }

    /** Sends the waiting changes in order. Stops at the first one the server does not answer. */
    public void send(String token) {
        lock.unlocked(() -> {
            sending.lock();
            return null;
        });
        try {
            JsonObject change = first();
            while (change != null && sendOne(change, token)) {
                change = first();
            }
        } catch (OfflineException e) {
            LOG.log(Level.FINE, "Changes wait for the server", e);
        } finally {
            sending.unlock();
        }
    }

    private JsonObject first() {
        return db.get("SELECT * FROM outbox ORDER BY id LIMIT 1");
    }

    /** Returns false when the change must be tried again later. */
    private boolean sendOne(JsonObject change, String token) {
        String method = Json.text(change, "method");
        String path = Json.text(change, "path");
        JsonElement body = Json.parse(Json.text(change, "body"));
        ApiResponse answer = server.send(method, path, body == null || body.isJsonNull() ? null : body, token, ServerClient.WRITE_TIMEOUT);
        boolean refused = REFUSED.contains(answer.getStatus()) || Json.integer(change, "tries") >= MAX_TRIES;
        if (!answer.isOk() && !refused) {
            if (answer.getStatus() != 401) {
                db.run("UPDATE outbox SET tries = tries + 1 WHERE id = ?", Json.id(change));
            }
            return false;
        }
        if (!answer.isOk()) {
            // A refused change is given up; the next refresh brings the server's values here
            LOG.log(Level.WARNING, "Change not accepted by the server: {0} {1} {2} {3}", new Object[] {method, path, answer.getStatus(), answer.getMessage()});
        }
        long now = System.currentTimeMillis();
        db.transaction(() -> {
            db.run("DELETE FROM outbox WHERE id = ?", Json.id(change));
            for (long id : ids(List.of(change))) {
                db.run("UPDATE sales SET synced_at = ? WHERE hosted_id = ?", now, id);
                if (method.equals("DELETE")) {
                    deleted.put(id, now);
                }
            }
        });
        return true;
    }
}
