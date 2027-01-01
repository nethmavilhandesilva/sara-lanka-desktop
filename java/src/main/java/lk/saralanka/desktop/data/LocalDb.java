package lk.saralanka.desktop.data;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The SQLite file on this computer. It holds the bill lines that are not printed yet, plus what is needed
 * to move them safely to the hosted database.
 *
 * <p>The tables are the same as in version 1.x of the program, so its file is simply used further.
 * The class is not thread safe: callers hold the {@link DataLock}.
 */
public class LocalDb implements AutoCloseable {

    /** Local lines get ids far above any hosted id, so the two can never be confused. */
    public static final long LOCAL_ID_BASE = 9_000_000_000_000L;

    private static final long KEEP_MILLIS = Duration.ofDays(60).toMillis();

    private static final String[] TABLES = {
        "CREATE TABLE IF NOT EXISTS sales ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "customer_code TEXT NOT NULL, customer_name TEXT, supplier_code TEXT NOT NULL,"
            + "code TEXT, item_code TEXT NOT NULL, item_name TEXT NOT NULL,"
            + "weight REAL NOT NULL, price_per_kg REAL NOT NULL, packs INTEGER NOT NULL, total REAL NOT NULL,"
            + "commission_amount REAL NOT NULL DEFAULT 0, SupplierPricePerKg REAL NOT NULL DEFAULT 0,"
            + "SupplierTotal REAL NOT NULL DEFAULT 0, profit REAL NOT NULL DEFAULT 0,"
            + "bill_printed TEXT, Processed TEXT NOT NULL DEFAULT 'N', bill_no TEXT,"
            + "given_amount REAL, credit_transaction TEXT NOT NULL DEFAULT 'N', credit_set INTEGER NOT NULL DEFAULT 0,"
            + "breakdown_history TEXT, updated TEXT, Date TEXT, UniqueCode TEXT,"
            + "created_at TEXT NOT NULL, updated_at TEXT NOT NULL,"
            + "upload_key TEXT NOT NULL UNIQUE,"       // the server saves a line with the same key only once
            + "sent INTEGER NOT NULL DEFAULT 0,"       // 1: sent to the server, but no clear answer yet
            + "sent_at INTEGER, sent_after_id INTEGER)",
        "CREATE INDEX IF NOT EXISTS idx_sales_supplier ON sales(supplier_code)",
        "CREATE INDEX IF NOT EXISTS idx_sales_customer ON sales(customer_code)",
        // The screen's own key of each new line, so a line sent twice by the screen is stored once
        "CREATE TABLE IF NOT EXISTS line_keys (client_key TEXT PRIMARY KEY, local_id INTEGER NOT NULL, at INTEGER NOT NULL)",
        // Lines that were moved to the hosted database: local id -> hosted id
        "CREATE TABLE IF NOT EXISTS moved (local_id INTEGER PRIMARY KEY, hosted_id INTEGER NOT NULL, at INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS idx_moved_hosted ON moved(hosted_id)",
        // Changes the server does not have yet, sent one after the other in this order
        "CREATE TABLE IF NOT EXISTS outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, method TEXT, path TEXT, body TEXT, tries INTEGER NOT NULL DEFAULT 0)",
        // Copies of held lines that were removed here because the server no longer has them
        "CREATE TABLE IF NOT EXISTS removed (id INTEGER PRIMARY KEY AUTOINCREMENT, line TEXT NOT NULL, at INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS logins (token_hash TEXT PRIMARY KEY, user TEXT NOT NULL, at INTEGER NOT NULL)",
        // Copies of server lists (items, suppliers, ...), so entry keeps working while the internet is down
        "CREATE TABLE IF NOT EXISTS cache (key TEXT PRIMARY KEY, value TEXT NOT NULL, at INTEGER NOT NULL)",
    };

    /** Columns added after version 1.0.0: table, column, type. Older files get them when they are opened. */
    private static final String[][] NEW_COLUMNS = {
        {"sales", "station", "TEXT NOT NULL DEFAULT 'main'"},  // the computer the line was typed on
        {"sales", "sent_by", "TEXT"},                          // the login that sent it
        {"sales", "hosted_id", "INTEGER"},                     // held bills: id of the same line in MySQL
        {"sales", "hosted_by", "TEXT"},                        // whose login saved it there
        {"sales", "synced_at", "INTEGER"},                     // when both were last equal
        {"sales", "retry_at", "INTEGER"},
        {"sales", "supplier_bill_printed", "TEXT"},
        {"sales", "supplier_bill_no", "TEXT"},
        {"moved", "station", "TEXT"},
        {"outbox", "ids", "TEXT"},                             // the hosted ids a waiting change is about
    };

    private final Connection connection;

    public LocalDb(Path file) {
        try {
            connection = DriverManager.getConnection("jdbc:sqlite:" + file);
            execute("PRAGMA journal_mode = WAL");
            execute("PRAGMA synchronous = FULL");
            execute("PRAGMA busy_timeout = 5000");
            for (String table : TABLES) {
                execute(table);
            }
            addNewColumns();
            execute("CREATE INDEX IF NOT EXISTS idx_sales_hosted ON sales(hosted_id)");
            if (get("SELECT 1 AS found FROM sqlite_sequence WHERE name = 'sales'") == null) {
                run("INSERT INTO sqlite_sequence(name, seq) VALUES ('sales', ?)", LOCAL_ID_BASE);
            }
            deleteOldEntries();
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    private void addNewColumns() throws SQLException {
        for (String[] column : NEW_COLUMNS) {
            Set<String> existing = new HashSet<>();
            all("PRAGMA table_info(" + column[0] + ")").forEach(row -> existing.add(Json.text(row, "name")));
            if (!existing.contains(column[1])) {
                execute(String.format(Locale.ROOT, "ALTER TABLE %s ADD COLUMN %s %s", column[0], column[1], column[2]));
            }
        }
    }

    private void deleteOldEntries() {
        long oldest = System.currentTimeMillis() - KEEP_MILLIS;
        for (String table : new String[] {"line_keys", "moved", "logins", "removed"}) {
            run("DELETE FROM " + table + " WHERE at < ?", oldest);
        }
    }

    private void execute(String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private PreparedStatement prepare(String sql, Object... values) throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql);
        for (int i = 0; i < values.length; i++) {
            statement.setObject(i + 1, values[i]);
        }
        return statement;
    }

    /** Returns the first row, or null. */
    public JsonObject get(String sql, Object... values) {
        List<JsonObject> rows = all(sql, values);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Returns all rows; each row is an object with the column names as fields. */
    public List<JsonObject> all(String sql, Object... values) {
        try (PreparedStatement statement = prepare(sql, values); ResultSet result = statement.executeQuery()) {
            ResultSetMetaData columns = result.getMetaData();
            List<JsonObject> rows = new ArrayList<>();
            while (result.next()) {
                JsonObject row = new JsonObject();
                for (int i = 1; i <= columns.getColumnCount(); i++) {
                    Object value = result.getObject(i);
                    row.add(columns.getColumnLabel(i), value == null ? JsonNull.INSTANCE : Json.element(value));
                }
                rows.add(row);
            }
            return rows;
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    /** Runs an INSERT, UPDATE or DELETE. */
    public void run(String sql, Object... values) {
        try (PreparedStatement statement = prepare(sql, values)) {
            statement.executeUpdate();
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    public long lastInsertId() {
        return (long) Json.number(get("SELECT last_insert_rowid() AS id"), "id");
    }

    public long count(String sql, Object... values) {
        return (long) Json.number(get(sql, values), "n");
    }

    /** Runs the work completely or, when it fails, not at all. */
    public <T> T transaction(Supplier<T> work) {
        try {
            if (!connection.getAutoCommit()) {
                return work.get(); // already part of a transaction
            }
            connection.setAutoCommit(false);
            try {
                T result = work.get();
                connection.commit();
                return result;
            } catch (RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    public void transaction(Runnable work) {
        transaction(() -> {
            work.run();
            return null;
        });
    }

    /** Writes a copy of the database to a new file. */
    public void backupTo(Path target) {
        run("VACUUM INTO ?", target.toString());
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new DatabaseException(e);
        }
    }

    /** A problem with the SQLite file. */
    public static class DatabaseException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        DatabaseException(SQLException cause) {
            super(cause.getMessage(), cause);
        }
    }
}
