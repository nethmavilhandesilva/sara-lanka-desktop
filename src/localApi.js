// Stands between the (unchanged) web screens and the hosted Laravel API.
//
//   * lines of the bill being typed         -> SQLite on this computer only
//   * F5 (hold)                             -> the bill stays in SQLite and is also saved in the hosted database;
//                                              from then on every change is made in both
//   * printing a bill                       -> its lines are only in the hosted database
//   * lists and the supplier bill screen    -> hosted records + SQLite records, each line once
//   * everything else (reports, loans, ...) -> passed to the hosted API as it is, nothing is kept here
//
// A held line in SQLite knows its hosted record (hosted_id). Changes wait in the outbox and are sent in
// order, so they also arrive after the internet was away. The hosted record decides when both differ and
// nothing is waiting: a bill edited, printed or deleted on the website changes here too.
//
// Two computers can work on one SQLite file: the second one sends its requests here (see link.js).
// Every request then says which computer ("station") it comes from. The bill a cashier is still typing
// (bill_printed is empty) is shown only on that computer; held (F5) and printed bills are shown on both.
//
// A line is deleted from SQLite only after the server has confirmed it. Each line carries an
// upload_key the server remembers, so sending it again after a lost answer never saves it twice.
const crypto = require('node:crypto');
const { LOCAL_ID_BASE } = require('./localDb');

const LINES_PER_REQUEST = 100;
const READ_TIMEOUT_MS = 12000;
const WRITE_TIMEOUT_MS = 45000;
const PASS_TIMEOUT_MS = 120000;
const RETRY_REFUSED_MS = 5 * 60000;
const KEY_KNOWN_MS = 20 * 3600 * 1000; // the server remembers upload keys for a day
const SETTLE_AFTER_MS = 60000; // longer than WRITE_TIMEOUT_MS: a slow request may still finish on the server
const CACHED_LISTS = ['/customers', '/items', '/suppliers', '/settings', '/supplier-commissions'];

// Same list as SupplierController::GRAM_DEDUCTION_SUPPLIERS: their bills drop the grams of each weight
const GRAM_DEDUCTION_SUPPLIERS = ['NVDS', 'SANJ'];

const SUPPLIER_FIELDS = ['id', 'supplier_code', 'customer_code', 'item_name', 'weight', 'price_per_kg', 'commission_amount',
    'total', 'packs', 'bill_no', 'SupplierTotal', 'SupplierPricePerKg', 'SupplierPackCost', 'CustomerPackCost',
    'supplier_bill_printed', 'supplier_bill_no', 'loan_taken'];
const NUMBER_FIELDS = ['weight', 'price_per_kg', 'total', 'packs', 'commission_amount', 'SupplierPricePerKg', 'SupplierTotal',
    'given_amount', 'pack_due', 'CustomerPackCost', 'CustomerPackLabour', 'SupplierPackCost', 'SupplierWeight'];

const up = (value) => String(value ?? '').trim().toUpperCase();
const num = (value) => parseFloat(value) || 0;
const round2 = (value) => Math.round((value + Number.EPSILON) * 100) / 100;
const clean = (value) => Number(value.toFixed(6)); // removes float noise such as 12.299999999999999
const isNumeric = (value) => value !== null && value !== '' && typeof value !== 'boolean' && Number.isFinite(Number(value));
const md5 = (data) => crypto.createHash('md5').update(JSON.stringify(data)).digest('hex');
const isPrinted = (row) => row.bill_printed === 'Y';
const sameLine = (a, b) => ['customer_code', 'supplier_code', 'item_code'].every(f => up(a[f]) === up(b[f]))
    && Math.abs(num(a.weight) - num(b.weight)) < 0.001 && Math.abs(num(a.price_per_kg) - num(b.price_per_kg)) < 0.006 && Number(a.packs) === Number(b.packs);
/** The request did not even leave this computer */
const NEVER_SENT = /ERR_(INTERNET_DISCONNECTED|NAME_NOT_RESOLVED|CONNECTION_REFUSED|ADDRESS_UNREACHABLE|PROXY_CONNECTION_FAILED|NETWORK_ACCESS_DENIED)|ENOTFOUND|ECONNREFUSED/;

class HttpError extends Error {
    constructor(status, message, extra = {}) { super(message); this.status = status; this.body = { message, error: message, ...extra }; }
}
class OfflineError extends HttpError {
    constructor(neverSent = false) { super(503, 'No connection to the server. Please check the internet connection.'); this.neverSent = neverSent; }
}

const json = (data, status = 200) => new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } });

class LocalApi {
    /** confirmDayProcess(lineCount): asked before day process while unprinted lines are in SQLite */
    constructor({ db, backendUrl, fetch, confirmDayProcess = async () => true, log = console }) {
        Object.assign(this, { db, backendUrl: backendUrl.replace(/\/+$/, ''), fetch, confirmDayProcess, log });
        this.hosted = new Map();        // user id -> Map(hosted id -> record), the last list the server gave
        this.screenParts = new Map();   // supplier screen parts by request, with the server's version
        this.chain = Promise.resolve();
        this.lastSettle = 0;
        this.refreshing = false;
        this.gone = new Map();          // hosted ids deleted here a moment ago -> time
        this.syncWaiting = false;
        this.lastSync = 0;
    }

    // ---------------------------------------------------------------- requests

    async handle(request, path, search = '', station = 'main') {
        const req = { method: request.method, path, search, query: new URLSearchParams(search), headers: request.headers, raw: null, station };
        try {
            if (!['GET', 'HEAD'].includes(req.method)) req.raw = Buffer.from(await request.arrayBuffer());
            const handler = this.route(req);
            return handler ? await handler() : await this.passThrough(req);
        } catch (error) {
            if (error instanceof HttpError) return json(error.body, error.status);
            this.log.error('Local API:', req.method, path, error);
            return json({ message: `Desktop app error: ${error.message}`, error: error.message }, 500);
        }
    }

    route(req) {
        const { method, path } = req;
        const is = (m, p) => method === m && path === p;
        let match;

        if (is('POST', '/login')) return () => this.login(req);
        if (is('GET', '/sales')) return () => this.salesList(req);
        if (is('GET', '/sales/changes')) return () => this.salesChanges(req);
        if (is('GET', '/sales/all-sales-data')) return () => this.allSalesData(req);
        if (is('POST', '/sales')) return () => this.storeOne(req);
        if (is('POST', '/sales/bulk-store')) return () => this.bulkStore(req);
        if (is('POST', '/sales/mark-all-processed')) return () => this.hold(req);
        if (is('POST', '/sales/mark-printed')) return () => this.printCustomerBill(req);
        if (is('POST', '/sales/process-day')) return () => this.processDay(req);
        if (is('PUT', '/sales/bulk-update-supplier')) return () => this.bulkUpdate(req, 'transaction_ids');
        if (is('POST', '/sales/bulk-update-supplier') || is('POST', '/sales/bulk-update-customer')) return () => this.bulkUpdate(req, 'sale_ids');
        if (method === 'GET' && (match = path.match(/^\/sales\/customer\/given-amount\/(.+)$/))) return () => this.givenAmountOf(req, decodeURIComponent(match[1]));
        if ((match = path.match(/^\/sales\/(\d+)(\/given-amount|\/update-supplier)?$/)) && ['PUT', 'DELETE'].includes(method)) {
            return () => this.changeOne(req, Number(match[1]), match[2] || '');
        }

        if (is('GET', '/suppliers/screen')) return () => this.supplierScreen(req);
        if (is('GET', '/suppliers/bill-status-summary')) return () => this.supplierSummary(req);
        if (is('POST', '/suppliers/mark-as-printed')) return () => this.printSupplierBill(req);
        if (is('POST', '/suppliers/resend-sms')) return () => this.forwardWithHostedIds(req, 'transaction_ids');
        if (method === 'GET' && (match = path.match(/^\/suppliers\/([^/]+)\/(unprinted-details|details)$/))) return () => this.supplierDetails(req, decodeURIComponent(match[1]));

        if (method === 'GET' && CACHED_LISTS.includes(path)) return () => this.cachedList(req);
        if (path.startsWith('/supplier-commissions') && method !== 'GET') return () => this.changeCommission(req);
        return null;
    }

    body(req) {
        try { return JSON.parse(req.raw?.toString('utf8') || '{}') || {}; } catch { throw new HttpError(400, 'The request is not valid JSON.'); }
    }

    /** Sends a request to the hosted API. Throws OfflineError when there is no answer. */
    async send(req, { method = req.method, path = req.path, search = '', data, timeout = WRITE_TIMEOUT_MS } = {}) {
        const headers = { Accept: 'application/json' };
        const authorization = req.headers.get('authorization');
        if (authorization) headers.Authorization = authorization;
        if (data !== undefined) headers['Content-Type'] = 'application/json';
        let response, text;
        try {
            response = await this.fetch(`${this.backendUrl}/api${path}${search}`, {
                method, headers, signal: AbortSignal.timeout(timeout), ...(data !== undefined && { body: JSON.stringify(data) }),
            });
            text = await response.text();
        } catch (error) {
            this.log.warn(`No answer: ${method} ${path}: ${error.message}`);
            throw new OfflineError(NEVER_SENT.test(`${error.message} ${error.cause?.code || ''}`));
        }
        let parsed = null;
        try { parsed = JSON.parse(text); } catch { /* an HTML error page of the web host */ }
        return { ok: response.ok && parsed !== null, status: response.ok && parsed === null ? 502 : response.status, data: parsed ?? { message: 'Unexpected answer from the server' } };
    }

    async passThrough(req, path = req.path, base = '/api') {
        const headers = {};
        for (const name of ['authorization', 'accept', 'content-type', 'x-csrf-token']) {
            const value = req.headers.get(name);
            if (value) headers[name] = value;
        }
        let response;
        try {
            response = await this.fetch(`${this.backendUrl}${base}${path}${req.search}`, {
                method: req.method, headers, signal: AbortSignal.timeout(PASS_TIMEOUT_MS), ...(req.raw?.length && { body: req.raw }),
            });
        } catch (error) {
            this.log.warn(`No answer: ${req.method} ${path}: ${error.message}`);
            throw new OfflineError();
        }
        const out = new Headers();
        for (const name of ['content-type', 'content-disposition', 'cache-control', 'last-modified', 'etag']) {
            const value = response.headers.get(name);
            if (value) out.set(name, value);
        }
        return new Response([204, 304].includes(response.status) ? null : response.body, { status: response.status, headers: out });
    }

    /** One job at a time for everything that moves lines to the server */
    exclusive(job) {
        const run = this.chain.then(job);
        this.chain = run.catch(() => { });
        return run;
    }

    // ---------------------------------------------------------------- login

    tokenHash(token) { return crypto.createHash('sha256').update(token).digest('hex'); }

    async login(req) {
        const answer = await this.send(req, { data: this.body(req) });
        if (answer.ok && answer.data.token && answer.data.user) {
            const { user_id, id, role } = answer.data.user;
            this.db.run('INSERT OR REPLACE INTO logins(token_hash, user, at) VALUES (?, ?, ?)',
                this.tokenHash(answer.data.token), JSON.stringify({ user_id: String(user_id ?? id), role }), Date.now());
        }
        return json(answer.data, answer.status);
    }

    user(req) {
        const token = (req.headers.get('authorization') || '').replace(/^Bearer\s+/i, '');
        const row = token && this.db.get('SELECT user FROM logins WHERE token_hash = ?', this.tokenHash(token));
        if (!row) throw new HttpError(401, 'Unauthenticated.');
        return { ...JSON.parse(row.user), station: req.station };
    }

    // ---------------------------------------------------------------- copies of server lists

    readCache(key) {
        const row = this.db.get('SELECT value, at FROM cache WHERE key = ?', key);
        return row ? { value: JSON.parse(row.value), at: row.at } : null;
    }
    writeCache(key, value) {
        this.db.run('INSERT OR REPLACE INTO cache(key, value, at) VALUES (?, ?, ?)', key, JSON.stringify(value), Date.now());
    }

    async fetchList(req, path, timeout = READ_TIMEOUT_MS) {
        const answer = await this.send(req, { method: 'GET', path, timeout });
        if (answer.ok) {
            const before = path === '/supplier-commissions' ? this.readCache(path) : null;
            this.writeCache(path, answer.data);
            if (path === '/supplier-commissions' && md5(before?.value ?? null) !== md5(answer.data)) this.recalculateCommissions();
        }
        return answer;
    }

    async cachedList(req) {
        if (req.search) return this.passThrough(req);
        try {
            const answer = await this.fetchList(req, req.path);
            return json(answer.data, answer.status);
        } catch (error) {
            const copy = error instanceof OfflineError && this.readCache(req.path);
            if (copy) return json(copy.value);
            throw error;
        }
    }

    listOf(path) {
        const value = this.readCache(path)?.value;
        const list = Array.isArray(value) ? value : value?.data;
        return Array.isArray(list) ? list : [];
    }

    /** Makes sure the list is here and not older than maxAge; an old copy is used when the server is away */
    async ensureList(req, path, maxAgeMs) {
        const copy = this.readCache(path);
        if (copy && Date.now() - copy.at < maxAgeMs) return;
        try {
            await this.fetchList(req, path, copy ? 4000 : READ_TIMEOUT_MS);
        } catch (error) {
            if (!copy) throw error;
        }
    }

    refreshListsInBackground(req) {
        if (this.refreshing) return;
        this.refreshing = true;
        (async () => {
            for (const path of ['/items', '/supplier-commissions', '/settings']) await this.ensureList(req, path, 3 * 60000).catch(() => { });
        })().finally(() => { this.refreshing = false; });
    }

    async changeCommission(req) {
        const answer = await this.send(req, { ...(req.raw?.length && { data: this.body(req) }) });
        if (answer.ok) await this.fetchList(req, '/supplier-commissions').catch(() => { });
        return json(answer.data, answer.status);
    }

    // ---------------------------------------------------------------- calculations (same as the Laravel models)

    commissionFor(supplierCode, price) {
        if (!(price > 0)) return 0;
        const setting = this.listOf('/supplier-commissions').find(c => up(c.supplier_code) === up(supplierCode));
        if (!setting) return 0;
        const value = num(setting.commission_value);
        return round2(Math.min(setting.commission_type === 'S' ? price * value / 100 : value, price));
    }

    /** Total, commission and supplier figures that follow from weight, price and supplier */
    amounts({ weight, price_per_kg: price, supplier_code }) {
        const commission = this.commissionFor(supplier_code, price);
        const supplierPrice = clean(Math.abs(price - commission));
        const total = clean(weight * price);
        const supplierTotal = clean(weight * supplierPrice);
        return { total, commission_amount: commission, SupplierPricePerKg: supplierPrice, SupplierTotal: supplierTotal, profit: clean(total - supplierTotal) };
    }

    recalculateCommissions() {
        this.db.transaction(() => {
            for (const row of this.db.all('SELECT * FROM sales')) {
                const amounts = this.amounts(row);
                if (amounts.commission_amount !== row.commission_amount) this.updateRow(row.id, amounts);
            }
        });
    }

    itemOf(code) { return this.listOf('/items').find(i => up(i.no) === up(code)); }

    // ---------------------------------------------------------------- SQLite records

    row(id) { return this.db.get('SELECT * FROM sales WHERE id = ?', id); }

    /** SQLite records this login may see (role "User" sees only its own, as on the server) */
    allRows(user) {
        return user.role === 'User'
            ? this.db.all('SELECT * FROM sales WHERE UniqueCode = ? ORDER BY id', user.user_id)
            : this.db.all('SELECT * FROM sales ORDER BY id');
    }

    /** The same without the bills that are being typed on the other computer */
    rows(user) { return this.allRows(user).filter(row => row.bill_printed || row.station === user.station); }

    /** Hosted ids of lines of a bill that is still being typed on the other computer (moved there by a supplier bill) */
    typedElsewhere(user) {
        const ids = [];
        for (const sale of this.hostedRows(user).values()) {
            if (!sale.bill_printed && this.db.get('SELECT 1 FROM moved WHERE hosted_id = ? AND station <> ?', sale.id, user.station)) ids.push(sale.id);
        }
        return new Set(ids);
    }

    updateRow(id, changes) {
        const names = Object.keys(changes);
        this.db.run(`UPDATE sales SET ${names.map(n => `${n} = ?`).join(', ')}, updated_at = ? WHERE id = ?`,
            ...names.map(n => changes[n] ?? null), new Date().toISOString(), id);
    }

    /** A SQLite record in the shape the server sends its records in */
    toSale(row, user) {
        const { upload_key, sent, sent_at, sent_after_id, sent_by, station, credit_set, hosted_id, hosted_by, synced_at, retry_at, ...fields } = row;
        const sale = {
            ...fields,
            breakdown_history: JSON.parse(row.breakdown_history || '[]'),
            pack_due: 0, CustomerPackCost: 0, CustomerPackLabour: 0, SupplierPackCost: 0, SupplierWeight: row.weight,
            loan_amount: null, loan_taken: null,
        };
        // The server sends decimal columns as text ("100.00"): do the same, so equal prices compare equal
        const sample = user && this.hostedRows(user).values().next().value;
        if (sample) {
            for (const field of NUMBER_FIELDS) {
                if (typeof sample[field] === 'string' && typeof sale[field] === 'number') {
                    sale[field] = sale[field].toFixed((sample[field].split('.')[1] || '').length);
                }
            }
        }
        return sale;
    }

    /** ids of the screens -> SQLite records and hosted ids. Ids of lines moved meanwhile are translated. */
    split(ids) {
        const local = [];
        const hosted = new Set();
        for (const id of new Set((ids || []).map(Number))) {
            if (!(id > LOCAL_ID_BASE)) { if (id > 0) hosted.add(id); continue; }
            const row = this.row(id);
            if (row) local.push(row);
            else {
                const moved = this.db.get('SELECT hosted_id FROM moved WHERE local_id = ?', id);
                if (moved) hosted.add(moved.hosted_id);
            }
        }
        return { local, hosted: [...hosted] };
    }

    /**
     * A line that is being sent, or whose last sending got no clear answer, may already be on the server: find out
     * before changing it. A held line can be edited meanwhile: the difference is sent when the answer is known.
     */
    async makeEditable(req, rows, { deleting = false } = {}) {
        if (!rows.some(r => r.sent)) return;
        const found = this.exclusive(async () => { await this.syncHeld(req); await this.settle(req); }).catch(() => { });
        await Promise.race([found, new Promise(resolve => setTimeout(resolve, 8000).unref())]);
        if (rows.map(r => this.row(r.id)).some(r => r?.sent === 1 && (deleting || r.bill_printed !== 'N'))) {
            throw new HttpError(423, 'මෙම බිල සර්වරයට යවමින් පවතී. විනාඩියකින් නැවත උත්සාහ කරන්න. / This bill is still being sent to the server. Please try again in a minute.');
        }
    }

    validateLine(line) {
        for (const field of ['supplier_code', 'customer_code', 'item_code', 'item_name']) {
            if (!String(line[field] ?? '').trim()) return `The ${field.replace('_', ' ')} field is required.`;
        }
        for (const field of ['weight', 'price_per_kg', 'total', 'packs']) {
            if (!isNumeric(line[field])) return `The ${field.replace(/_/g, ' ')} field must be a number.`;
        }
        if (line.given_amount !== null && line.given_amount !== undefined && !isNumeric(line.given_amount)) return 'The given amount field must be a number.';
        if (!this.itemOf(line.item_code)) return 'The selected item code is invalid.';
        return null;
    }

    /** Same rules as SalesEntryController::saveSaleLine, saved in SQLite */
    saveLine(line, user) {
        const bagWeight = num(this.itemOf(line.item_code)?.bag_real_price);
        const packs = parseInt(line.packs) || 0;
        const price = num(line.price_per_kg);
        const weight = clean(num(line.weight) - bagWeight * packs);
        const customer = String(line.customer_code).trim().toUpperCase();
        const billPrinted = line.bill_printed === 'N' ? 'N' : null;
        const now = new Date();
        const entry = {
            time: now.toLocaleTimeString('en-US', { hour: '2-digit', minute: '2-digit', hour12: true, timeZone: 'Asia/Colombo' }),
            weight: num(line.weight), packs,
        };

        // An unpriced line is added to the customer's open unpriced record of the same item and supplier
        if (price === 0) {
            const open = this.db.get(`SELECT * FROM sales WHERE upper(customer_code) = ? AND upper(item_code) = ? AND upper(supplier_code) = ?
                AND price_per_kg = 0 AND Processed = 'N' AND sent = 0 AND UniqueCode = ? AND station = ? ORDER BY id DESC LIMIT 1`,
                customer, up(line.item_code), up(line.supplier_code), user.user_id, user.station);
            if (open) {
                this.updateRow(open.id, {
                    weight: clean(open.weight + weight), packs: open.packs + packs, total: 0, SupplierTotal: 0, profit: 0,
                    breakdown_history: JSON.stringify([...JSON.parse(open.breakdown_history || '[]'), entry]),
                });
                this.queueEdit(open.id);
                return this.row(open.id);
            }
        }

        const today = now.toLocaleDateString('en-CA');
        const fields = {
            customer_code: customer, customer_name: line.customer_name || null, supplier_code: String(line.supplier_code).trim(),
            item_code: String(line.item_code), item_name: line.item_name, weight, price_per_kg: price, packs,
            ...this.amounts({ weight, price_per_kg: price, supplier_code: line.supplier_code }),
            bill_printed: billPrinted, given_amount: isNumeric(line.given_amount) ? Number(line.given_amount) : null,
            breakdown_history: JSON.stringify([entry]), Date: this.readCache('/settings')?.value?.value || today, UniqueCode: user.user_id,
            created_at: now.toISOString(), updated_at: now.toISOString(), upload_key: crypto.randomUUID(), station: user.station,
        };
        const names = Object.keys(fields);
        const { lastInsertRowid } = this.db.run(`INSERT INTO sales(${names.join(', ')}) VALUES (${names.map(() => '?').join(', ')})`, ...Object.values(fields));
        return this.row(Number(lastInsertRowid));
    }

    async prepareForSaving(req) {
        await this.ensureList(req, '/items', Infinity);
        await this.ensureList(req, '/supplier-commissions', Infinity);
        await this.ensureList(req, '/settings', Infinity).catch(() => { });
    }

    /** Saves the screen's waiting lines. Same answer as the server's bulk-store. */
    saveScreenLines(lines, user) {
        return lines.map((line) => {
            const client_key = line.client_key ?? null;
            if (!client_key) return { client_key, ok: false, error: 'The client key field is required.' };
            const known = this.db.get('SELECT local_id FROM line_keys WHERE client_key = ?', client_key);
            if (known) {
                const row = this.row(known.local_id);
                return { client_key, ok: true, sale: row ? this.toSale(row, user) : null, localId: known.local_id };
            }
            const error = this.validateLine(line);
            if (error) return { client_key, ok: false, error };
            const row = this.db.transaction(() => {
                const saved = this.saveLine(line, user);
                this.db.run('INSERT INTO line_keys(client_key, local_id, at) VALUES (?, ?, ?)', client_key, saved.id, Date.now());
                return saved;
            });
            return { client_key, ok: true, sale: this.toSale(row, user), localId: row.id };
        });
    }

    async bulkStore(req) {
        const user = this.user(req);
        const { lines } = this.body(req);
        if (!Array.isArray(lines) || !lines.length) throw new HttpError(422, 'The lines field is required.');
        // Lines added to a bill that is already printed belong to the hosted bill (the screens do not do this now)
        if (lines.some(l => l.bill_printed === 'Y')) return this.passThrough(req);
        await this.prepareForSaving(req);
        const results = this.saveScreenLines(lines, user).map(({ localId, ...result }) => {
            if (!result.ok || result.sale) return result;
            const moved = this.db.get('SELECT hosted_id FROM moved WHERE local_id = ?', localId);
            return { ...result, sale: (moved && this.hostedRows(user).get(moved.hosted_id)) || null };
        });
        return json({ success: true, results });
    }

    async storeOne(req) {
        const user = this.user(req);
        const line = this.body(req);
        if (line.bill_printed === 'Y') return this.passThrough(req);
        await this.prepareForSaving(req);
        const error = this.validateLine(line);
        if (error) throw new HttpError(422, error);
        return json({ success: true, message: 'Saved on this computer', data: this.toSale(this.saveLine(line, user), user) });
    }

    // ---------------------------------------------------------------- lists: hosted + SQLite

    hostedRows(user) {
        if (!this.hosted.has(user.user_id)) {
            const rows = this.readCache(`sales:${user.user_id}`)?.value || [];
            this.hosted.set(user.user_id, new Map(rows.map(r => [r.id, r])));
        }
        return this.hosted.get(user.user_id);
    }

    setHostedRows(user, rows) {
        this.hosted.set(user.user_id, new Map(rows.map(r => [r.id, r])));
        this.writeCache(`sales:${user.user_id}`, rows);
    }

    /** Hosted records that are not listed as such: the twins of SQLite lines, lines deleted here, and a bill being typed elsewhere */
    hiddenIds(user) {
        const hidden = this.typedElsewhere(user);
        for (const row of this.db.all('SELECT hosted_id FROM sales WHERE hosted_id IS NOT NULL')) hidden.add(row.hosted_id);
        for (const job of this.db.all("SELECT ids FROM outbox WHERE method = 'DELETE'")) JSON.parse(job.ids || '[]').forEach(id => hidden.add(id));
        for (const [id, at] of this.gone) if (Date.now() - at < 60000) hidden.add(id); else this.gone.delete(id);
        return hidden;
    }

    visibleHosted(user, sales) {
        const hidden = this.hiddenIds(user);
        return hidden.size ? sales.filter(s => !hidden.has(s.id)) : sales;
    }

    /** The server's list was read (asked for at `since`): what changed there is changed in the held lines here */
    followHosted(user, since) {
        const waiting = new Set(this.db.all('SELECT ids FROM outbox').flatMap(job => JSON.parse(job.ids || '[]')));
        const hosted = this.hostedRows(user);
        this.db.transaction(() => {
            for (const row of this.db.all('SELECT * FROM sales WHERE hosted_id IS NOT NULL')) {
                if (user.role === 'User' && row.hosted_by !== user.user_id) continue; // not in this login's list
                if (row.synced_at >= since || waiting.has(row.hosted_id)) continue;
                const sale = hosted.get(row.hosted_id);
                if (!sale || isPrinted(sale)) this.removeHeld(row, { keepCopy: !sale });
                else this.takeOver(row, sale);
            }
        });
    }

    removeHeld(row, { keepCopy }) {
        if (keepCopy) this.db.run('INSERT INTO removed(line, at) VALUES (?, ?)', JSON.stringify(row), Date.now());
        this.db.run('INSERT OR REPLACE INTO moved(local_id, hosted_id, at, station) VALUES (?, ?, ?, ?)', row.id, row.hosted_id, Date.now(), row.station);
        this.db.run('DELETE FROM sales WHERE id = ?', row.id);
    }

    /** Gives a held line the values of its hosted record, when they differ */
    takeOver(row, sale) {
        const values = {
            customer_code: sale.customer_code, customer_name: sale.customer_name ?? null, supplier_code: sale.supplier_code, item_code: sale.item_code, item_name: sale.item_name,
            weight: num(sale.weight), price_per_kg: num(sale.price_per_kg), packs: Number(sale.packs) || 0, given_amount: sale.given_amount === null || sale.given_amount === undefined ? null : num(sale.given_amount),
            credit_transaction: sale.credit_transaction ?? row.credit_transaction, supplier_bill_printed: sale.supplier_bill_printed ?? null, supplier_bill_no: sale.supplier_bill_no ?? null,
        };
        const same = (a, b) => (typeof b === 'number' && a !== null ? Math.abs(a - b) < 0.001 : (a ?? null) === b);
        const changes = Object.fromEntries(Object.entries(values).filter(([name, value]) => value !== undefined && !same(row[name], value)));
        if (!Object.keys(changes).length) return;
        this.updateRow(row.id, { ...changes, ...this.amounts({ ...row, ...changes }) });
    }

    async salesList(req) {
        const user = this.user(req);
        this.refreshListsInBackground(req);
        this.settleInBackground(req);
        this.syncInBackground(req);
        const since = Date.now();
        const local = () => this.rows(user).map(r => this.toSale(r, user));
        let answer;
        try {
            answer = await this.send(req, { search: req.search, timeout: 60000 });
        } catch (error) {
            // No internet: the last known hosted list and this computer's records
            return json({ sales: [...this.visibleHosted(user, [...this.hostedRows(user).values()]), ...local()], as_of: null, offline: true });
        }
        if (!answer.ok) return json(answer.data, answer.status);
        const sales = answer.data.sales || answer.data.data || (Array.isArray(answer.data) ? answer.data : []);
        this.setHostedRows(user, sales);
        this.followHosted(user, since);
        return json({ sales: [...this.visibleHosted(user, sales), ...local()], as_of: answer.data.as_of ?? null });
    }

    async salesChanges(req) {
        const user = this.user(req);
        this.refreshListsInBackground(req);
        this.settleInBackground(req);
        this.syncInBackground(req);
        const since = Date.now();
        const answer = await this.send(req, { search: req.search, timeout: READ_TIMEOUT_MS });
        if (!answer.ok) return json(answer.data, answer.status);
        const { ids, changed } = answer.data;
        const known = this.hostedRows(user);
        const next = new Map(known);
        for (const sale of changed) next.set(sale.id, sale);
        const open = new Set(ids);
        for (const id of next.keys()) if (!open.has(id)) next.delete(id);
        if (next.size !== known.size || changed.some(s => JSON.stringify(known.get(s.id)) !== JSON.stringify(s))) this.setHostedRows(user, [...next.values()]);
        this.followHosted(user, since);

        const local = this.rows(user).map(r => this.toSale(r, user));
        const hidden = this.hiddenIds(user);
        return json({
            ...answer.data,
            ids: [...ids.filter(id => !hidden.has(id)), ...local.map(s => s.id)],
            changed: [...changed.filter(sale => !hidden.has(sale.id)), ...local],
        });
    }

    async allSalesData(req) {
        const user = this.user(req);
        const answer = await this.send(req, { timeout: 60000 });
        if (!answer.ok) return json(answer.data, answer.status);
        const sales = [...this.rows(user).map(r => this.toSale(r, user)).reverse(), ...this.visibleHosted(user, answer.data.sales)];
        return json({ ...answer.data, sales, count: sales.length });
    }

    async givenAmountOf(req, customerCode) {
        const user = this.user(req);
        const latest = this.rows(user).filter(r => up(r.customer_code) === up(customerCode) && r.given_amount !== null)
            .sort((a, b) => (a.updated_at < b.updated_at ? 1 : -1))[0];
        return latest ? json({ success: true, given_amount: latest.given_amount }) : this.passThrough(req);
    }

    // ---------------------------------------------------------------- edits, deletes, hold (F5)

    async changeOne(req, id, action) {
        const { local, hosted } = this.split([id]);
        if (!local.length) {
            if (!hosted.length) throw new HttpError(404, 'This record no longer exists.');
            return this.changeHosted(req, hosted[0], action);
        }
        const user = this.user(req);
        await this.makeEditable(req, local, { deleting: req.method === 'DELETE' });
        const row = this.row(id);
        if (!row) return this.changeOne(req, id, action); // it turned out to be on the server already

        if (req.method === 'DELETE') {
            this.db.transaction(() => {
                this.db.run('DELETE FROM sales WHERE id = ?', id);
                if (row.hosted_id) this.addToOutbox('DELETE', `/sales/${row.hosted_id}`, null, [row.hosted_id]);
            });
            this.flushOutbox(req);
            return json({ success: true, message: 'Sales record deleted successfully.' });
        }
        const data = this.body(req);
        if (action === '/given-amount') {
            if (!isNumeric(data.given_amount) || Number(data.given_amount) < 0) throw new HttpError(422, 'The given amount field must be a number.');
            this.updateRow(id, { given_amount: Number(data.given_amount), credit_transaction: data.credit_transaction === 'Y' ? 'Y' : 'N', credit_set: 1 });
            if (row.hosted_id) this.queueGivenAmount(this.row(id));
            this.flushOutbox(req);
            return json({ status: 'success', message: 'Given amount and credit status updated successfully', sale: this.toSale(this.row(id), user) });
        }
        if (action === '/update-supplier') {
            this.moveRows([row], data.supplier_code, data.customer_code);
            this.flushOutbox(req);
            return json({ message: 'Record updated successfully', data: this.toSale(this.row(id), user) });
        }
        return this.editLocal(req, row, data, user);
    }

    async editLocal(req, row, data, user) {
        const line = { ...data, supplier_code: data.supplier_code || row.supplier_code };
        const error = this.validateLine(line);
        if (error) throw new HttpError(422, error);
        for (const field of ['weight', 'price_per_kg', 'packs']) if (Number(line[field]) < 0) throw new HttpError(422, `The ${field.replace(/_/g, ' ')} field must be at least 0.`);

        const price = Number(line.price_per_kg);
        const withRelated = line.update_related_price === true;
        const sameGroup = (s) => up(s.customer_code) === up(line.customer_code) && up(s.item_code) === up(line.item_code) && up(s.supplier_code) === up(line.supplier_code);
        let changedThere = false; // the change goes to the hosted database with the edit of a held line
        this.db.transaction(() => {
            const weight = Number(line.weight);
            this.updateRow(row.id, {
                customer_code: line.customer_code, customer_name: line.customer_name ?? row.customer_name, supplier_code: line.supplier_code,
                code: line.item_code, item_code: line.item_code, item_name: line.item_name, weight, packs: parseInt(line.packs) || 0, price_per_kg: price,
                ...this.amounts({ weight, price_per_kg: price, supplier_code: line.supplier_code }),
                given_amount: isNumeric(line.given_amount) ? Number(line.given_amount) : row.given_amount,
                bill_printed: line.bill_printed === 'N' ? 'N' : row.bill_printed, updated: 'Y',
            });
            const related = withRelated ? this.priceRelated(line, price, user, row.id) : [];
            // One edit is enough: the server gives the price to the related lines itself
            const held = [row.id, ...related].map(id => this.row(id)).filter(r => r.hosted_id);
            if (held.length) changedThere = this.queueEdit(held[0].id, { withRelated, ids: held.map(r => r.hosted_id) });
        });
        this.flushOutbox(req);

        if (!withRelated) return json({ success: true, sales: [this.toSale(this.row(row.id), user)] });
        // The price also goes to this customer's unprinted lines of the item that are only in the hosted database
        let hostedSales = [];
        const related = changedThere ? null : this.visibleHosted(user, [...this.hostedRows(user).values()]).find(s => !isPrinted(s) && sameGroup(s));
        if (related) {
            const answer = await this.send(req, {
                method: 'PUT', path: `/sales/${related.id}`,
                data: { ...line, weight: num(related.weight), packs: parseInt(related.packs) || 0, given_amount: null, bill_no: null, bill_printed: null, total: num(related.weight) * price },
            }).catch(() => null);
            if (answer?.ok) hostedSales = answer.data.sales || [];
            else this.log.warn('Related price was not changed on the server for sale', related.id);
        }
        return json({ success: true, sales: [...this.rows(user).filter(sameGroup).map(r => this.toSale(r, user)), ...hostedSales] });
    }

    /** Gives this customer's other SQLite lines of the item the new price. Lines being sent keep theirs. */
    priceRelated({ customer_code, item_code, supplier_code, item_name }, price, user, exceptId = 0) {
        const related = this.db.all('SELECT * FROM sales WHERE upper(customer_code) = ? AND upper(item_code) = ? AND upper(supplier_code) = ? AND id <> ? AND sent = 0',
            up(customer_code), up(item_code), up(supplier_code), exceptId).filter(row => row.bill_printed || row.station === user.station);
        for (const row of related) {
            this.updateRow(row.id, { item_name, price_per_kg: price, updated: 'Y', ...this.amounts({ weight: row.weight, price_per_kg: price, supplier_code: row.supplier_code }) });
        }
        return related.map(r => r.id);
    }

    async changeHosted(req, id, action) {
        const data = req.raw?.length ? this.body(req) : undefined;
        const answer = await this.send(req, { path: `/sales/${id}${action}`, data });
        if (answer.ok && req.method === 'PUT' && !action && data.update_related_price === true && Array.isArray(answer.data.sales)) {
            const user = this.user(req);
            const edited = answer.data.sales.find(s => s.id === id);
            if (edited && !isPrinted(edited)) {
                const ids = this.db.transaction(() => this.priceRelated(edited, num(edited.price_per_kg), user));
                answer.data.sales.push(...ids.map(i => this.toSale(this.row(i), user)));
            }
        }
        return json(answer.data, answer.status);
    }

    /** Gives records another supplier and/or customer */
    moveRows(rows, supplierCode, customerCode) {
        for (const row of rows) {
            const supplier_code = supplierCode ? up(supplierCode) : row.supplier_code;
            this.updateRow(row.id, { supplier_code, ...(customerCode && { customer_code: up(customerCode) }), ...this.amounts({ ...row, supplier_code }) });
        }
        const ids = rows.map(r => r.hosted_id).filter(Boolean);
        if (ids.length) {
            this.addToOutbox('PUT', '/sales/bulk-update-supplier', {
                transaction_ids: ids, ...(supplierCode && { supplier_code: up(supplierCode) }), ...(customerCode && { customer_code: up(customerCode) }),
            }, ids);
        }
    }

    async bulkUpdate(req, idField) {
        const data = this.body(req);
        const first = this.split(data[idField]);
        await this.makeEditable(req, first.local);
        const { local, hosted } = this.split(data[idField]);
        if (!data.supplier_code && !data.customer_code) throw new HttpError(422, 'Provide at least one of supplier_code or customer_code.');
        if (!local.length) return this.forwardWithHostedIds(req, idField);

        const user = this.user(req);
        let answer = null;
        if (hosted.length) {
            answer = await this.send(req, { data: { ...data, [idField]: hosted } });
            if (!answer.ok) return json(answer.data, answer.status);
        }
        this.db.transaction(() => this.moveRows(local, data.supplier_code, data.customer_code));
        this.flushOutbox(req);
        const sales = [...(answer?.data.sales || []), ...local.map(r => this.toSale(this.row(r.id), user))];
        const count = local.length + (answer?.data.updated_count ?? answer?.data.sales?.length ?? 0);
        return json({ success: true, sales, updated_count: count, message: `${count} records updated successfully` });
    }

    async forwardWithHostedIds(req, idField) {
        const data = this.body(req);
        const answer = await this.send(req, { data: { ...data, [idField]: this.split(data[idField]).hosted } });
        return json(answer.data, answer.status);
    }

    /** F5: the bill goes to the unprinted list. Its SQLite lines stay there and are also saved in the hosted database. */
    async hold(req) {
        const user = this.user(req);
        const data = this.body(req);
        const all = !data.sales_ids?.length;
        const { local, hosted } = all ? { local: this.rows(user), hosted: [] } : this.split(data.sales_ids);
        if (hosted.length || all) {
            const answer = await this.send(req, { data: { ...data, ...(!all && { sales_ids: hosted }) } });
            if (!answer.ok) return json(answer.data, answer.status);
        }
        this.db.transaction(() => {
            const open = local.filter(r => r.Processed === 'N');
            open.forEach(r => this.updateRow(r.id, { Processed: 'Y', bill_printed: r.bill_printed || 'N' }));
            const ids = open.map(r => r.hosted_id).filter(Boolean);
            if (ids.length) this.addToOutbox('POST', '/sales/mark-all-processed', { sales_ids: ids }, ids);
        });
        this.syncNow(req); // in the background: F5 does not wait for the internet
        return json({ success: true, message: 'The bill was moved to the unprinted list.' });
    }

    // ---------------------------------------------------------------- moving lines to the hosted database

    toUploadLine(row) {
        // The server takes the bag weight off again, so it is added here
        const bagWeight = num(this.itemOf(row.item_code)?.bag_real_price) * row.packs;
        return {
            client_key: row.upload_key, supplier_code: row.supplier_code, customer_code: row.customer_code, customer_name: row.customer_name,
            item_code: row.item_code, item_name: row.item_name, weight: clean(row.weight + bagWeight), price_per_kg: row.price_per_kg,
            pack_due: 0, total: row.total, packs: row.packs, given_amount: row.given_amount, bill_printed: row.bill_printed, bill_no: null,
        };
    }

    markSent(rows, user) {
        const lastId = Math.max(0, ...this.hostedRows(user).keys());
        this.db.transaction(() => rows.forEach(r => this.db.run(
            'UPDATE sales SET sent = 1, sent_at = ?, sent_after_id = coalesce(sent_after_id, ?), sent_by = ? WHERE id = ?', Date.now(), lastId, user.user_id, r.id)));
    }

    /** The server certainly does not have these lines (any more) */
    markNotSent(rows, { newKey = false } = {}) {
        this.db.transaction(() => rows.forEach(r => this.db.run(
            'UPDATE sales SET sent = 0, sent_at = NULL, sent_after_id = NULL, sent_by = NULL, upload_key = ? WHERE id = ?', newKey ? crypto.randomUUID() : r.upload_key, r.id)));
    }

    /** The server has these lines: remove them from SQLite. pairs: [{row, sale}], printed: what the print changed */
    finishMove(req, pairs, printed = {}) {
        if (!pairs.length) return;
        const user = this.user(req);
        const known = this.hostedRows(user);
        this.setHostedRows(user, [...new Map([...known, ...pairs.map(({ sale }) => [sale.id, { ...sale, ...printed }])]).values()]);
        this.db.transaction(() => pairs.forEach(({ row, sale }) => {
            const now = this.row(row.id);
            this.db.run('INSERT OR REPLACE INTO moved(local_id, hosted_id, at, station) VALUES (?, ?, ?, ?)', row.id, sale.id, Date.now(), row.station);
            this.db.run('DELETE FROM sales WHERE id = ?', row.id);
            // Edited here while it was on its way
            if (now && !sameLine(now, row)) this.addToOutbox('PUT', `/sales/${sale.id}`, this.toEdit(now, { bill_printed: null }), [sale.id]);
            if (row.hosted_id) return; // was there already, with all its changes
            if (Math.abs(num(sale.weight) - row.weight) > 0.001) this.log.warn(`Sale ${sale.id}: weight ${sale.weight} on the server, ${row.weight} here`);
            // Not part of a new line on the server, so they follow separately
            if (row.credit_set) this.addToOutbox('PUT', `/sales/${sale.id}/given-amount`, { given_amount: row.given_amount, credit_transaction: row.credit_transaction }, [sale.id]);
        }));
        this.flushOutbox(req);
    }

    /** Takes lines that were saved on the server, but whose bill was not printed, back off it */
    async takeBack(req, pairs) {
        for (const { row, sale } of pairs) {
            // Only a record that was created for this line; an unpriced line may have been added to an older one
            const isOwnRecord = sale.id > (this.row(row.id)?.sent_after_id ?? Infinity) && Math.abs(num(sale.weight) - row.weight) < 0.001;
            const answer = isOwnRecord ? await this.send(req, { method: 'DELETE', path: `/sales/${sale.id}`, timeout: READ_TIMEOUT_MS }).catch(() => null) : null;
            if (answer?.ok || answer?.status === 404) this.markNotSent([row], { newKey: true });
            else this.finishMove(req, [{ row, sale }]);
        }
    }

    pair(rows, results) {
        const byKey = new Map(rows.map(r => [r.upload_key, r]));
        return results.filter(r => r.ok && r.sale && byKey.has(r.client_key)).map(r => ({ row: byKey.get(r.client_key), sale: r.sale }));
    }

    /** True when the answer itself says that nothing was saved */
    nothingSaved(answer) { return [400, 401, 403, 404, 405, 413, 419, 422, 429].includes(answer.status); }

    /** Saves SQLite lines on the server (they stay in SQLite until finishMove). Throws when one is refused. */
    async upload(req, rows, user) {
        const pairs = [];
        for (let i = 0; i < rows.length; i += LINES_PER_REQUEST) {
            const batch = rows.slice(i, i + LINES_PER_REQUEST);
            this.markSent(batch, user);
            const answer = await this.send(req, { method: 'POST', path: '/sales/bulk-store', data: { lines: batch.map(r => this.toUploadLine(r)) } });
            const results = answer.ok ? answer.data.results || [] : [];
            pairs.push(...this.pair(batch, results));
            const refused = results.filter(r => !r.ok);
            if (!answer.ok && this.nothingSaved(answer)) this.markNotSent(batch);
            else this.markNotSent(batch.filter(r => refused.some(x => x.client_key === r.upload_key)));
            if (!answer.ok || pairs.length !== i + batch.length) {
                await this.takeBack(req, pairs);
                throw new HttpError(answer.ok ? 422 : answer.status, refused[0]?.error || answer.data.message || answer.data.error || 'The bill could not be saved on the server.');
            }
        }
        return pairs;
    }

    printCustomerBill(req) {
        return this.exclusive(async () => {
            const user = this.user(req);
            const data = this.body(req);
            let results = null;
            if (data.lines?.length) {
                await this.prepareForSaving(req);
                results = this.saveScreenLines(data.lines, user);
                if (results.some(r => !r.ok)) return json({ status: 'lines_failed', results: results.map(({ localId, ...r }) => r) });
            }
            const { local, hosted } = this.split([...(data.sales_ids || []), ...(results || []).map(r => r.localId)]);
            if (!local.length && !hosted.length) throw new HttpError(400, 'No sales IDs provided.', { status: 'error' });
            const { lines, ...rest } = data;
            const print = (extra) => this.send(req, { data: { ...rest, ...extra } });
            const held = local.filter(r => r.hosted_id);
            const fresh = local.filter(r => !r.hosted_id);
            await this.sendChangesOf(req, [...hosted, ...held.map(r => r.hosted_id)]);
            const there = [...new Set([...hosted, ...held.map(r => r.hosted_id)])];
            const heldPairs = held.map(row => ({ row, sale: { ...this.toSale(row, user), ...this.hostedRows(user).get(row.hosted_id), id: row.hosted_id } }));
            const printed = () => ({ bill_printed: 'Y', Processed: 'Y', bill_no: String(answer.data.bill_no) });

            let answer;
            let pairs = [];
            if (!fresh.length) {
                answer = await print({ sales_ids: there });
            } else {
                await this.ensureList(req, '/items', 30000); // bag weights must be the server's current ones
                // Usual case: lines saved and bill printed in one request
                let separately = fresh.length > LINES_PER_REQUEST;
                if (!separately) {
                    this.markSent(fresh, user);
                    answer = await print({ sales_ids: there, lines: fresh.map(r => this.toUploadLine(r)) });
                    if (this.nothingSaved(answer)) this.markNotSent(fresh);
                    pairs = this.pair(fresh, answer.data.results || []);
                    // A server version that does not know `lines` ignores them
                    separately = (answer.status === 400 || (answer.ok && answer.data.status === 'success')) && !answer.data.results;
                    if (answer.ok && answer.data.status === 'lines_failed') {
                        this.markNotSent(fresh.filter(r => !pairs.some(p => p.row.id === r.id)));
                        await this.takeBack(req, pairs);
                    }
                }
                if (separately) {
                    pairs = await this.upload(req, fresh, user);
                    answer = await print({ sales_ids: [...there, ...pairs.map(p => p.sale.id)] });
                    if (!answer.ok && this.nothingSaved(answer)) await this.takeBack(req, pairs);
                }
            }
            pairs = [...heldPairs, ...pairs];
            if (answer.ok && answer.data.status === 'success') this.finishMove(req, pairs, printed());

            const saleOf = new Map(pairs.map(p => [p.row.id, p.sale]));
            if (results) {
                answer.data.results = results.map(({ localId, ...result }) => {
                    const moved = this.db.get('SELECT hosted_id FROM moved WHERE local_id = ?', localId);
                    const sale = saleOf.get(localId) || result.sale || (moved && { ...this.hostedRows(user).get(moved.hosted_id), id: moved.hosted_id });
                    return { ...result, sale: sale || null };
                });
            } else delete answer.data.results;
            return json(answer.data, answer.status);
        });
    }

    /**
     * A supplier bill gets its number from the server, so lines that are only in SQLite are saved there first.
     * Their customer bills are not printed yet: they also stay in SQLite, now with the supplier bill's number.
     */
    printSupplierBill(req) {
        return this.exclusive(async () => {
            const user = this.user(req);
            const data = this.body(req);
            const { local, hosted } = this.split(data.transaction_ids);
            const held = local.filter(r => r.hosted_id);
            const fresh = local.filter(r => !r.hosted_id);
            const there = [...hosted, ...held.map(r => r.hosted_id)];
            await this.sendChangesOf(req, there);
            let pairs = [];
            if (fresh.length) {
                await this.ensureList(req, '/items', 30000);
                pairs = await this.upload(req, fresh, user);
            }
            const answer = await this.send(req, { data: { ...data, transaction_ids: [...new Set([...there, ...pairs.map(p => p.sale.id)])] } });
            if (answer.ok && answer.data.new_bill_no) {
                this.keepBoth(req, pairs, user);
                this.db.transaction(() => local.filter(r => this.row(r.id)).forEach(r => this.updateRow(r.id, { supplier_bill_printed: 'Y', supplier_bill_no: answer.data.new_bill_no, synced_at: Date.now() })));
            } else if (pairs.length && !answer.ok) {
                await this.takeBack(req, pairs.filter(p => p.row.bill_printed !== 'N')); // the server undoes a supplier bill that failed
                this.keepBoth(req, pairs.filter(p => p.row.bill_printed === 'N'), user);
            }
            return json(answer.data, answer.status);
        });
    }

    // ---------------------------------------------------------------- held bills: the same lines in SQLite and in the hosted database

    syncNow(req) {
        if (this.syncWaiting) return;
        this.syncWaiting = true;
        this.lastSync = Date.now();
        this.exclusive(async () => { this.syncWaiting = false; await this.syncHeld(req); }).catch(() => { });
    }

    /** With every refresh of the screens, at most every 10 seconds */
    syncInBackground(req) {
        this.flushOutbox(req);
        if (Date.now() - this.lastSync > 10000 && this.db.get("SELECT 1 FROM sales WHERE bill_printed = 'N' AND hosted_id IS NULL")) this.syncNow(req);
    }

    /** Saves held lines that are only in SQLite in the hosted database as well. Each login saves its own, so the server knows whose they are. */
    async syncHeld(req) {
        const user = this.user(req);
        const waiting = this.db.all("SELECT * FROM sales WHERE bill_printed = 'N' AND hosted_id IS NULL AND UniqueCode = ? ORDER BY id", user.user_id)
            .filter(r => !(r.retry_at > Date.now()) && !(r.sent && Date.now() - r.sent_at > KEY_KNOWN_MS));
        if (!waiting.length) return;
        await this.ensureList(req, '/items', 30000);
        // The server adds an unpriced line to an open one of the same item. One at a time, each closed before the next, keeps them apart.
        const priced = waiting.filter(r => r.price_per_kg !== 0);
        const batches = waiting.filter(r => r.price_per_kg === 0).map(r => [r]);
        for (let i = 0; i < priced.length; i += LINES_PER_REQUEST) batches.push(priced.slice(i, i + LINES_PER_REQUEST));
        for (const batch of batches) {
            const rows = batch.map(r => this.row(r.id)).filter(r => r && !r.hosted_id);
            if (!rows.length) continue;
            this.markSent(rows, user);
            let answer;
            try {
                answer = await this.send(req, { method: 'POST', path: '/sales/bulk-store', data: { lines: rows.map(r => this.toUploadLine(r)) } });
            } catch (error) {
                if (error.neverSent) this.markNotSent(rows);
                throw error;
            }
            const later = (refused, reason) => {
                this.markNotSent(refused);
                refused.forEach(r => this.db.run('UPDATE sales SET retry_at = ? WHERE id = ?', Date.now() + RETRY_REFUSED_MS, r.id));
                this.log.warn(`Held line(s) ${refused.map(r => r.id)} not saved on the server yet: ${reason}`);
            };
            if (!answer.ok) {
                if (this.nothingSaved(answer) && answer.status !== 401) later(rows, answer.data.message || answer.status);
                return;
            }
            const results = new Map((answer.data.results || []).map(r => [r.client_key, r]));
            const refused = rows.filter(r => results.get(r.upload_key)?.ok === false);
            if (refused.length) later(refused, results.get(refused[0].upload_key).error);
            // Saved before, but deleted there since: a new line
            this.markNotSent(rows.filter(r => results.get(r.upload_key)?.ok && !results.get(r.upload_key).sale), { newKey: true });
            this.keepBoth(req, this.pair(rows, [...results.values()]), user);
            await this.flushOutbox(req);
            if (rows[0].price_per_kg === 0 && this.db.get('SELECT 1 FROM outbox')) return;
        }
    }

    /** These SQLite lines now also exist in the hosted database. pairs: [{row, sale}] */
    keepBoth(req, pairs, user) {
        this.finishMove(req, pairs.filter(({ sale }) => isPrinted(sale))); // printed there meanwhile
        this.db.transaction(() => {
            const close = [];
            for (const { row, sale } of pairs.filter(p => !isPrinted(p.sale))) {
                const now = this.row(row.id);
                if (!now) continue;
                // An unpriced line can have been added to an older record there, which then has the weight of both
                const added = now.price_per_kg === 0 && !(sale.id > now.sent_after_id);
                const other = this.db.get('SELECT * FROM sales WHERE hosted_id = ? AND id <> ?', sale.id, row.id);
                if (other) {
                    this.takeOver(other, sale);
                    this.removeHeld({ ...now, hosted_id: sale.id }, { keepCopy: false });
                    continue;
                }
                this.db.run('UPDATE sales SET hosted_id = ?, hosted_by = ?, synced_at = ?, retry_at = NULL, sent = 0, sent_at = NULL, sent_after_id = NULL, sent_by = NULL WHERE id = ?',
                    sale.id, user.user_id, Date.now(), row.id);
                if (added) this.takeOver(now, sale);
                else if (!sameLine(now, sale)) this.queueEdit(row.id); // edited here while it was on its way
                if (now.credit_set) this.queueGivenAmount(this.row(row.id));
                if (now.Processed === 'Y' || now.price_per_kg === 0) close.push(sale.id);
            }
            if (close.length) this.addToOutbox('POST', '/sales/mark-all-processed', { sales_ids: close }, close);
        });
        this.flushOutbox(req);
    }

    toEdit(row, extra = {}) {
        return {
            customer_code: row.customer_code, customer_name: row.customer_name, supplier_code: row.supplier_code, item_code: row.item_code, item_name: row.item_name,
            weight: row.weight, price_per_kg: row.price_per_kg, packs: row.packs, total: row.total, given_amount: row.given_amount, bill_printed: 'N', ...extra,
        };
    }

    /** The present values of a held line go to its hosted record. ids: every hosted record this changes */
    queueEdit(id, { withRelated = false, ids } = {}) {
        const row = this.row(id);
        if (!row.hosted_id) return false;
        this.addToOutbox('PUT', `/sales/${row.hosted_id}`, this.toEdit(row, { bill_printed: row.bill_printed, update_related_price: withRelated }), ids || [row.hosted_id]);
        return true;
    }

    queueGivenAmount(row) {
        this.addToOutbox('PUT', `/sales/${row.hosted_id}/given-amount`, { given_amount: row.given_amount, credit_transaction: row.credit_transaction }, [row.hosted_id]);
    }

    /** Before printing: the server must have every change of these records */
    async sendChangesOf(req, ids) {
        const waiting = () => this.db.all('SELECT ids FROM outbox').some(job => JSON.parse(job.ids || '[]').some(id => ids.includes(id)));
        if (waiting()) await this.flushOutbox(req);
        if (waiting()) throw new OfflineError();
    }

    settleInBackground(req) {
        if (Date.now() - this.lastSettle < 10000 || !this.db.get('SELECT 1 FROM sales WHERE sent = 1 AND sent_at < ?', Date.now() - 8000)) return;
        this.lastSettle = Date.now();
        this.exclusive(() => this.settle(req)).catch(() => { });
    }

    /**
     * Lines that were sent without a clear answer (connection lost while printing): look on the server.
     * There and printed -> the move is finished. There but not printed -> taken back.
     * Not there after a minute -> it never arrived; the line is an ordinary SQLite record again.
     */
    async settle(req) {
        const user = this.user(req);
        // Role "User" gets only its own records from the server, so it cannot judge the lines another login sent
        // Held lines are simply sent again with the same key (syncHeld) as long as the server remembers it
        const waiting = this.db.all('SELECT * FROM sales WHERE sent = 1 ORDER BY id').filter(r => (user.role !== 'User' || r.sent_by === user.user_id)
            && !(r.bill_printed === 'N' && r.UniqueCode === user.user_id && Date.now() - r.sent_at < KEY_KNOWN_MS));
        if (!waiting.length) return;
        const answer = await this.send(req, { method: 'GET', path: '/sales', search: '', timeout: 30000 });
        if (!answer.ok) return;
        const sales = answer.data.sales || [];
        const taken = new Set(this.db.all('SELECT hosted_id FROM moved UNION SELECT hosted_id FROM sales WHERE hosted_id IS NOT NULL').map(m => m.hosted_id));
        for (const row of waiting) {
            const sale = sales.find(s => s.id > row.sent_after_id && !taken.has(s.id)
                && up(s.customer_code) === up(row.customer_code) && up(s.supplier_code) === up(row.supplier_code) && up(s.item_code) === up(row.item_code)
                && Number(s.packs) === row.packs && Math.abs(num(s.weight) - row.weight) < 0.001 && Math.abs(num(s.price_per_kg) - row.price_per_kg) < 0.006);
            if (sale) {
                taken.add(sale.id);
                if (isPrinted(sale) || sale.supplier_bill_printed === 'Y') this.finishMove(req, [{ row, sale }]);
                else if (Date.now() - row.sent_at > SETTLE_AFTER_MS) await this.takeBack(req, [{ row, sale }]);
            } else if (Date.now() - row.sent_at > SETTLE_AFTER_MS) this.markNotSent([row], { newKey: true });
        }
    }

    addToOutbox(method, path, body, ids = []) {
        this.db.run('INSERT INTO outbox(method, path, body, ids) VALUES (?, ?, ?, ?)', method, path, JSON.stringify(body), JSON.stringify(ids));
    }

    /** Sends the waiting changes in order. Stops at the first one the server does not answer. */
    flushOutbox(req) {
        this.outboxRunning ??= (async () => {
            for (let job; (job = this.db.get('SELECT * FROM outbox ORDER BY id LIMIT 1'));) {
                const body = JSON.parse(job.body);
                const answer = await this.send(req, { method: job.method, path: job.path, ...(body && { data: body }) });
                const refused = [400, 404, 405, 422].includes(answer.status) || job.tries >= 10;
                if (!answer.ok && !refused) {
                    if (answer.status !== 401) this.db.run('UPDATE outbox SET tries = tries + 1 WHERE id = ?', job.id);
                    break;
                }
                // A refused change is given up; the next refresh then brings the server's values here
                if (!answer.ok) this.log.warn(`Change not accepted by the server: ${job.method} ${job.path} ${answer.status} ${answer.data.message || ''} ${job.body}`);
                this.db.transaction(() => {
                    this.db.run('DELETE FROM outbox WHERE id = ?', job.id);
                    for (const id of JSON.parse(job.ids || '[]')) {
                        this.db.run('UPDATE sales SET synced_at = ? WHERE hosted_id = ?', Date.now(), id);
                        if (job.method === 'DELETE') this.gone.set(id, Date.now());
                    }
                });
            }
        })().catch(() => { }).finally(() => { this.outboxRunning = null; });
        return this.outboxRunning;
    }

    // ---------------------------------------------------------------- supplier bills: hosted + SQLite

    supplierLines(user, supplierCode) {
        return this.allRows(user).filter(r => r.supplier_bill_printed !== 'Y' && up(r.supplier_code) === up(supplierCode)).map(row => {
            const sale = this.toSale(row, user);
            const line = Object.fromEntries(SUPPLIER_FIELDS.map(f => [f, sale[f] ?? null]));
            line.Date = new Date(row.created_at).toLocaleDateString('en-CA');
            if (GRAM_DEDUCTION_SUPPLIERS.includes(up(supplierCode))) {
                line.weight = Math.floor(row.weight);
                line.SupplierTotal = round2(line.weight * row.SupplierPricePerKg);
            }
            return line;
        });
    }

    /** Without the lines that are added from SQLite, and the ones deleted here */
    visibleSupplierLines(details) {
        const hidden = this.hiddenIds({ user_id: '', station: null });
        return details.filter(d => !hidden.has(d.id));
    }

    addSupplierSummary(summary, user) {
        const unprinted = [...(summary?.unprinted || [])];
        const listed = new Set(unprinted.map(s => up(s.supplier_code)));
        for (const row of this.allRows(user)) {
            if (row.supplier_bill_printed === 'Y' || listed.has(up(row.supplier_code))) continue;
            listed.add(up(row.supplier_code));
            unprinted.push({ supplier_code: row.supplier_code });
        }
        return { printed: summary?.printed || [], unprinted };
    }

    /** One part of the supplier screen from the server; its last copy when nothing changed or the server is away */
    async supplierScreen(req) {
        const user = this.user(req);
        const wantsSummary = req.query.get('summary') !== '0';
        const supplier = req.query.get('supplier') || '';
        const bill = req.query.get('bill') || '';
        const summaryKey = `${user.user_id}|summary`;
        const billKey = `${user.user_id}|${supplier}|${bill}`;
        const params = new URLSearchParams();
        if (!wantsSummary) params.set('summary', '0');
        else if (this.screenParts.has(summaryKey)) params.set('summary_v', this.screenParts.get(summaryKey).version);
        if (supplier) {
            params.set('supplier', supplier);
            if (bill) params.set('bill', bill);
            if (this.screenParts.has(billKey)) params.set('bill_v', this.screenParts.get(billKey).version);
        }
        try {
            const answer = await this.send(req, { search: `?${params}`, timeout: READ_TIMEOUT_MS });
            if (!answer.ok) return json(answer.data, answer.status);
            if (answer.data.summary) this.screenParts.set(summaryKey, { version: answer.data.summary_v, data: answer.data.summary });
            if (answer.data.bill) {
                this.screenParts.delete(billKey);
                this.screenParts.set(billKey, { version: answer.data.bill_v, data: answer.data.bill });
                if (this.screenParts.size > 200) this.screenParts.delete([...this.screenParts.keys()].find(k => k !== summaryKey));
            }
        } catch (error) {
            // Without internet the SQLite records are still shown; a printed bill needs the server
            if (!(error instanceof OfflineError) || (bill && !this.screenParts.has(billKey))) throw error;
        }

        const out = {};
        const add = (name, value) => {
            const version = md5(value);
            out[`${name}_v`] = version;
            if (req.query.get(`${name}_v`) !== version) out[name] = value;
        };
        if (wantsSummary) add('summary', this.addSupplierSummary(this.screenParts.get(summaryKey)?.data, user));
        if (supplier) {
            const part = this.screenParts.get(billKey)?.data
                || { details: [], profile: this.listOf('/suppliers').find(s => up(s.code) === up(supplier)) || null, loan: 0 };
            add('bill', bill ? part : { ...part, details: [...this.visibleSupplierLines(part.details || []), ...this.supplierLines(user, supplier)] });
        }
        return json(out);
    }

    async supplierSummary(req) {
        const user = this.user(req);
        const answer = await this.send(req, { timeout: READ_TIMEOUT_MS });
        return json(answer.ok ? this.addSupplierSummary(answer.data, user) : answer.data, answer.status);
    }

    async supplierDetails(req, supplierCode) {
        const user = this.user(req);
        const answer = await this.send(req, { timeout: READ_TIMEOUT_MS });
        return json(answer.ok && Array.isArray(answer.data) ? [...this.visibleSupplierLines(answer.data), ...this.supplierLines(user, supplierCode)] : answer.data, answer.status);
    }

    // ---------------------------------------------------------------- day process

    async processDay(req) {
        // Held bills belong to this day: make sure the server has them and their last changes
        await this.exclusive(async () => { await this.syncHeld(req); await this.flushOutbox(req); }).catch(() => { });
        if (this.db.get('SELECT 1 FROM outbox')) throw new HttpError(503, 'Some changes are not saved on the server yet. Check the internet connection and try again.', { success: false });
        const count = this.unsentCount();
        // The second computer asks its own cashier and then sends the request again
        if (count > 0 && req.station !== 'main' && !req.headers.get('x-day-confirmed')) throw new HttpError(409, 'Please confirm.', { success: false, unprinted: count });
        if (count > 0 && req.station === 'main' && !(await this.confirmDayProcess(count))) {
            throw new HttpError(409, 'Day process cancelled: hold (F5) or print the open bills first.', { success: false });
        }
        return this.exclusive(async () => {
            const answer = await this.send(req, { data: this.body(req), timeout: PASS_TIMEOUT_MS });
            if (answer.ok && answer.data.success) {
                this.setHostedRows(this.user(req), []);
                // The held bills are in the history now
                this.db.transaction(() => this.db.all('SELECT * FROM sales WHERE hosted_id IS NOT NULL').forEach(row => this.removeHeld(row, { keepCopy: true })));
            }
            return json(answer.data, answer.status);
        });
    }

    localCount() { return this.db.get('SELECT count(*) AS n FROM sales').n; }
    /** Lines that are only in SQLite */
    unsentCount() { return this.db.get('SELECT count(*) AS n FROM sales WHERE hosted_id IS NULL').n + this.db.get('SELECT count(*) AS n FROM outbox').n; }
}

module.exports = { LocalApi };
