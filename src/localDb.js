// The SQLite file on this computer. Holds the bill lines that are not printed yet, plus the small
// amount of bookkeeping needed to move them safely to the hosted database.
const { DatabaseSync } = require('node:sqlite');

// Local lines get ids far above any hosted id, so the two can never be confused
// (and stay below Number.MAX_SAFE_INTEGER for the screens).
const LOCAL_ID_BASE = 9_000_000_000_000;

// Columns added after version 1.0.0; older files get them when they are opened
const NEW_COLUMNS = {
    sales: { station: "TEXT NOT NULL DEFAULT 'main'", sent_by: 'TEXT', // the computer it was typed on; the login that sent it
        // Held bills are in both databases: the same line's id in MySQL, whose login saved it there, when both were last equal
        hosted_id: 'INTEGER', hosted_by: 'TEXT', synced_at: 'INTEGER', retry_at: 'INTEGER',
        supplier_bill_printed: 'TEXT', supplier_bill_no: 'TEXT',
    },
    moved: { station: 'TEXT' },
    outbox: { ids: 'TEXT' }, // the hosted ids a waiting change is about
};

const SCHEMA = `
CREATE TABLE IF NOT EXISTS sales (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  customer_code TEXT NOT NULL, customer_name TEXT, supplier_code TEXT NOT NULL,
  code TEXT, item_code TEXT NOT NULL, item_name TEXT NOT NULL,
  weight REAL NOT NULL, price_per_kg REAL NOT NULL, packs INTEGER NOT NULL, total REAL NOT NULL,
  commission_amount REAL NOT NULL DEFAULT 0, SupplierPricePerKg REAL NOT NULL DEFAULT 0,
  SupplierTotal REAL NOT NULL DEFAULT 0, profit REAL NOT NULL DEFAULT 0,
  bill_printed TEXT, Processed TEXT NOT NULL DEFAULT 'N', bill_no TEXT,
  given_amount REAL, credit_transaction TEXT NOT NULL DEFAULT 'N', credit_set INTEGER NOT NULL DEFAULT 0,
  breakdown_history TEXT, updated TEXT, Date TEXT, UniqueCode TEXT,
  created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
  upload_key TEXT NOT NULL UNIQUE,          -- the server saves a line with the same key only once
  sent INTEGER NOT NULL DEFAULT 0,          -- 1: sent to the server, but no clear answer yet
  sent_at INTEGER, sent_after_id INTEGER
);
CREATE INDEX IF NOT EXISTS idx_sales_supplier ON sales(supplier_code);
CREATE INDEX IF NOT EXISTS idx_sales_customer ON sales(customer_code);
-- The screen's own key of each new line, so a line sent twice by the screen is stored once
CREATE TABLE IF NOT EXISTS line_keys (client_key TEXT PRIMARY KEY, local_id INTEGER NOT NULL, at INTEGER NOT NULL);
-- Lines that were moved to the hosted database: local id -> hosted id (no bill data stays here)
CREATE TABLE IF NOT EXISTS moved (local_id INTEGER PRIMARY KEY, hosted_id INTEGER NOT NULL, at INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS idx_moved_hosted ON moved(hosted_id);
-- Changes the server does not have yet, sent one after the other in this order
CREATE TABLE IF NOT EXISTS outbox (id INTEGER PRIMARY KEY AUTOINCREMENT, method TEXT, path TEXT, body TEXT, tries INTEGER NOT NULL DEFAULT 0);
-- Copies of held lines that were removed here because the server no longer has them (kept 60 days, just in case)
CREATE TABLE IF NOT EXISTS removed (id INTEGER PRIMARY KEY AUTOINCREMENT, line TEXT NOT NULL, at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS logins (token_hash TEXT PRIMARY KEY, user TEXT NOT NULL, at INTEGER NOT NULL);
-- Copies of server lists (items, suppliers, ...) so entry keeps working while the internet is down
CREATE TABLE IF NOT EXISTS cache (key TEXT PRIMARY KEY, value TEXT NOT NULL, at INTEGER NOT NULL);
`;

function openLocalDb(file) {
    const db = new DatabaseSync(file);
    db.exec('PRAGMA journal_mode = WAL; PRAGMA synchronous = FULL; PRAGMA busy_timeout = 5000;');
    db.exec(SCHEMA);
    for (const [table, columns] of Object.entries(NEW_COLUMNS)) {
        const existing = new Set(db.prepare(`PRAGMA table_info(${table})`).all().map(c => c.name));
        for (const [name, type] of Object.entries(columns)) if (!existing.has(name)) db.exec(`ALTER TABLE ${table} ADD COLUMN ${name} ${type}`);
    }
    db.exec('CREATE INDEX IF NOT EXISTS idx_sales_hosted ON sales(hosted_id)');
    if (!db.prepare("SELECT 1 FROM sqlite_sequence WHERE name = 'sales'").get()) {
        db.prepare("INSERT INTO sqlite_sequence(name, seq) VALUES ('sales', ?)").run(LOCAL_ID_BASE);
    }
    const old = Date.now() - 60 * 24 * 3600 * 1000;
    for (const table of ['line_keys', 'moved', 'logins', 'removed']) db.prepare(`DELETE FROM ${table} WHERE at < ?`).run(old);

    const statements = new Map();
    const prepare = (sql) => {
        if (!statements.has(sql)) statements.set(sql, db.prepare(sql));
        return statements.get(sql);
    };
    return {
        get: (sql, ...args) => prepare(sql).get(...args),
        all: (sql, ...args) => prepare(sql).all(...args),
        run: (sql, ...args) => prepare(sql).run(...args),
        transaction(work) {
            db.exec('BEGIN IMMEDIATE');
            try {
                const result = work();
                db.exec('COMMIT');
                return result;
            } catch (error) {
                db.exec('ROLLBACK');
                throw error;
            }
        },
        backupTo: (target) => db.prepare('VACUUM INTO ?').run(target),
        close: () => db.close(),
    };
}

module.exports = { openLocalDb, LOCAL_ID_BASE };
