// Runs the local layer against a real copy of the Laravel backend with a TEST database (never the live one):
//   TEST_BACKEND_URL=http://127.0.0.1:8000 TEST_USER=.. TEST_PASSWORD=.. TEST_PASSWORD2=.. npm test
// Needs items CA (0.5 kg bag) and TO (no bag), suppliers NIM (10 % commission), PER (Rs. 6), SANJ (none).
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { openLocalDb, LOCAL_ID_BASE } = require('../src/localDb');
const { LocalApi } = require('../src/localApi');
const { startShare, RemoteApi } = require('../src/link');

const BACKEND = process.env.TEST_BACKEND_URL;
const options = { skip: !BACKEND && 'TEST_BACKEND_URL is not set', concurrency: false };

test('local bills', options, async (t) => {
    const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'sl-')), 'local.sqlite');
    let db = openLocalDb(file);
    let fault = null; // (url, options) => 'offline' | 'lose-answer' | Response
    const calls = [];
    const faultyFetch = async (url, init) => {
        calls.push(`${init.method} ${new URL(url).pathname}`);
        const kind = fault?.(url, init);
        if (kind === 'offline') throw new TypeError('net::ERR_INTERNET_DISCONNECTED');
        if (kind === 'timeout') throw new TypeError('The operation was aborted due to timeout');
        if (kind instanceof Response) return kind;
        const answer = await fetch(url, init);
        if (kind === 'lose-answer') { await answer.text(); throw new TypeError('connection lost'); }
        return answer;
    };
    const quiet = { warn() { }, error: console.error };
    const make = () => new LocalApi({ db, backendUrl: BACKEND, fetch: faultyFetch, log: quiet });
    let api = make();
    let token = '';
    const call = (method, url, data) => callOn(api, method, url, data);
    const callOn = async (target, method, url, data) => {
        const [p, q] = url.split('?');
        const request = new Request('http://x' + url, { method, headers: { Accept: 'application/json', 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, ...(data && { body: JSON.stringify(data) }) });
        const answer = await target.handle(request, p, q ? `?${q}` : '');
        return { status: answer.status, data: JSON.parse(await answer.text() || 'null') };
    };
    const direct = async (p) => (await fetch(`${BACKEND}/api${p}`, { headers: { Accept: 'application/json', Authorization: `Bearer ${token}` } })).json();
    const hosted = async () => (await direct('/sales')).sales;
    /** Everything that runs in the background is done */
    const idle = async () => { for (let i = 0; i < 4; i++) { await api.chain; await api.outboxRunning; } };
    const hold = async (...sales) => { const a = await call('POST', '/sales/mark-all-processed', { sales_ids: sales.map(x => x.id) }); await idle(); return a; };
    const twin = async (id) => { const { hosted_id } = db.get('SELECT hosted_id FROM sales WHERE id = ?', id); return (await hosted()).find(x => x.id === hosted_id); };
    const refresh = async () => (await call('GET', '/sales')).data.sales;
    const local = () => db.all('SELECT * FROM sales ORDER BY id');
    let n = 0;
    const line = (o = {}) => ({
        client_key: `k${Date.now()}-${++n}`, supplier_code: 'NIM', customer_code: 'KAM', customer_name: 'Kamal', item_code: 'TO', item_name: 'Tomato',
        weight: 10, price_per_kg: 100, pack_due: 0, total: 1000, packs: 2, given_amount: null, update_related_price: false, ...o,
    });
    const enter = async (...lines) => (await call('POST', '/sales/bulk-store', { lines })).data.results.map(r => { assert.equal(r.ok, true, r.error); return r.sale; });
    const printBody = (ids, customer = 'KAM') => ({ sales_ids: ids, customer_code: customer, customer_name: customer, loan_amount: 0, defer_sms: true });
    const clearAll = async () => { for (const s of local()) await call('DELETE', `/sales/${s.id}`); await idle(); };

    await t.test('login', async () => {
        assert.equal((await call('GET', '/sales')).status, 401);
        const { data } = await call('POST', '/login', { user_id: process.env.TEST_USER, password: process.env.TEST_PASSWORD, password2: process.env.TEST_PASSWORD2 });
        token = data.token;
        assert.ok(token);
    });

    await t.test('new lines are saved in SQLite only, with the amounts of the server', async () => {
        const before = (await hosted()).length;
        const l = line({ item_code: 'CA', item_name: 'Carrot', weight: 12.3, packs: 2 });
        const [sale] = await enter(l);
        assert.ok(sale.id > LOCAL_ID_BASE);
        assert.equal(Number(sale.weight), 11.3);
        assert.equal(Number(sale.commission_amount), 10);
        assert.equal(Number(sale.SupplierTotal), 1017);
        assert.equal((await hosted()).length, before);
        const [again] = await enter(l);
        assert.equal(again.id, sale.id);
        assert.equal(local().length, 1);
        const list = (await call('GET', '/sales')).data;
        assert.equal(list.sales.length, before + 1);
        const changes = (await call('GET', `/sales/changes?since=${encodeURIComponent(list.as_of)}`)).data;
        assert.ok(changes.ids.includes(sale.id) && changes.changed.some(s => s.id === sale.id));
    });

    await t.test('an invalid line is refused', async () => {
        const { data } = await call('POST', '/sales/bulk-store', { lines: [line({ item_code: 'ZZ' })] });
        assert.equal(data.results[0].ok, false);
    });

    await t.test('unpriced lines of the same item are added together, related price reaches both', async () => {
        const [a] = await enter(line({ price_per_kg: 0, total: 0, customer_code: 'SUN', weight: 5 }));
        const [b] = await enter(line({ price_per_kg: 0, total: 0, customer_code: 'SUN', weight: 7 }));
        assert.equal(a.id, b.id);
        assert.equal(Number(b.weight), 12);
        assert.equal(b.breakdown_history.length, 2);
        const [c] = await enter(line({ price_per_kg: 50, customer_code: 'SUN', weight: 1 }));
        const { data } = await call('PUT', `/sales/${a.id}`, { ...line({ customer_code: 'SUN', weight: 12, packs: 4, price_per_kg: 80 }), update_related_price: true });
        assert.deepEqual(data.sales.map(s => Number(s.total)).sort((x, y) => x - y), [80, 960]);
        assert.ok(data.sales.some(s => s.id === c.id));
        await call('DELETE', `/sales/${a.id}`); await call('DELETE', `/sales/${c.id}`);
        assert.equal(local().length, 1);
    });

    await t.test('F5 saves the bill in both databases, and the screens show it once', async () => {
        const before = (await hosted()).length;
        const [row] = local();
        assert.equal((await hold(row)).data.success, true);
        const [kept] = local();
        assert.deepEqual([kept.id, kept.bill_printed, kept.Processed], [row.id, 'N', 'Y']);
        assert.equal((await hosted()).length, before + 1);
        const there = await twin(row.id);
        assert.deepEqual([there.bill_printed, there.Processed, Number(there.weight), Number(there.total), there.customer_code], ['N', 'Y', 11.3, 1130, 'KAM']);
        const ids = (await refresh()).map(x => x.id);
        assert.ok(ids.includes(row.id) && !ids.includes(there.id));
        const { as_of } = (await call('GET', '/sales')).data;
        const changes = (await call('GET', `/sales/changes?since=${encodeURIComponent(as_of)}`)).data;
        assert.ok(changes.ids.includes(row.id) && !changes.ids.includes(there.id) && !changes.changed.some(x => x.id === there.id));
    });

    await t.test('edits and deletes of a held bill reach both databases', async () => {
        const [a, b] = await enter(line({ customer_code: 'SUN', weight: 4 }), line({ customer_code: 'SUN', weight: 6 }));
        await hold(a, b);
        await call('PUT', `/sales/${a.id}`, line({ customer_code: 'SUN', supplier_code: 'PER', weight: 5, price_per_kg: 120, packs: 3 }));
        await idle();
        let there = await twin(a.id);
        assert.deepEqual([Number(there.weight), Number(there.price_per_kg), there.packs, there.supplier_code, Number(there.SupplierTotal)], [5, 120, 3, 'PER', 570]);
        assert.equal(there.bill_printed, 'N');
        // The price goes to the related line in both with one change
        calls.length = 0;
        await call('PUT', `/sales/${a.id}`, { ...line({ customer_code: 'SUN', weight: 5, price_per_kg: 90 }), update_related_price: true });
        await idle();
        assert.equal(calls.filter(c => c.startsWith('PUT')).length, 1);
        assert.deepEqual(local().filter(x => x.customer_code === 'SUN').map(x => x.total), [450, 540]);
        assert.equal(Number((await twin(b.id)).total), 540);
        // Other customer for both, given amount
        await call('PUT', '/sales/bulk-update-supplier', { transaction_ids: [a.id, b.id], customer_code: 'b-2-6' });
        await call('PUT', `/sales/${b.id}/given-amount`, { given_amount: 100, credit_transaction: 'Y' });
        await idle();
        there = await twin(b.id);
        assert.deepEqual([there.customer_code, Number(there.given_amount), there.credit_transaction], ['B-2-6', 100, 'Y']);
        const gone = (await twin(a.id)).id;
        await call('DELETE', `/sales/${a.id}`);
        await idle();
        assert.ok(!(await hosted()).some(x => x.id === gone));
        assert.ok(!(await refresh()).some(x => x.id === a.id || x.id === gone));
        await call('DELETE', `/sales/${b.id}`);
        await idle();
    });

    await t.test('held, edited and deleted without internet: the server gets it all afterwards, in order', async () => {
        const before = (await hosted()).length;
        const [known] = await enter(line({ weight: 21 }));
        await hold(known);
        fault = () => 'offline';
        const [a, b] = await enter(line({ weight: 31 }), line({ weight: 41 }));
        await hold(a, b);
        assert.equal((await call('PUT', `/sales/${a.id}`, line({ weight: 32 }))).status, 200);
        assert.equal((await call('PUT', `/sales/${known.id}`, line({ weight: 22 }))).status, 200);
        assert.equal((await call('PUT', `/sales/${known.id}`, line({ weight: 23 }))).status, 200);
        assert.equal((await call('DELETE', `/sales/${b.id}`)).status, 200);
        await idle();
        fault = null;
        api.lastSync = 0;
        await refresh(); await idle(); await refresh();
        assert.equal((await hosted()).length, before + 2);
        assert.equal(Number((await twin(a.id)).weight), 32);
        assert.equal(Number((await twin(known.id)).weight), 23);
        assert.equal(local().find(x => x.id === known.id).weight, 23);
        await call('DELETE', `/sales/${a.id}`); await call('DELETE', `/sales/${known.id}`); await idle();
        assert.equal((await hosted()).length, before);
    });

    await t.test('answer lost while saving a held bill, then edited: one record with the new values', async () => {
        const before = (await hosted()).length;
        const [a] = await enter(line({ weight: 51 }));
        fault = (url) => (url.endsWith('bulk-store') ? 'lose-answer' : null);
        await hold(a);
        assert.equal(local().find(x => x.id === a.id).sent, 1);
        assert.equal((await call('PUT', `/sales/${a.id}`, line({ weight: 52 }))).status, 200);
        fault = null;
        api.lastSync = 0;
        await refresh(); await idle();
        assert.equal((await hosted()).length, before + 1);
        assert.equal(Number((await twin(a.id)).weight), 52);
        await call('DELETE', `/sales/${a.id}`); await idle();
    });

    await t.test('a held bill changed, printed or deleted on the website follows here', async () => {
        const [a, b, c] = await enter(line({ weight: 61 }), line({ weight: 62 }), line({ weight: 63 }));
        await hold(a, b, c);
        const web = (method, url, data) => fetch(`${BACKEND}/api${url}`, { method, headers: { Accept: 'application/json', 'Content-Type': 'application/json', Authorization: `Bearer ${token}` }, ...(data && { body: JSON.stringify(data) }) });
        const [ta, tb, tc] = [await twin(a.id), await twin(b.id), await twin(c.id)];
        await web('PUT', `/sales/${ta.id}`, line({ weight: 60, price_per_kg: 110 }));
        await web('DELETE', `/sales/${tb.id}`);
        await web('POST', '/sales/mark-printed', { ...printBody([tc.id]) });
        await new Promise(resolve => setTimeout(resolve, 20));
        const list = await refresh();
        assert.equal(Number(list.find(x => x.id === a.id).total), 6600);
        assert.ok(!list.some(x => x.id === b.id || x.id === c.id));
        assert.equal(list.find(x => x.id === tc.id).bill_printed, 'Y');
        assert.equal(JSON.parse(db.get('SELECT line FROM removed ORDER BY id DESC LIMIT 1').line).weight, 62); // a copy is kept
        await call('DELETE', `/sales/${a.id}`); await idle();
    });

    await t.test('unpriced held lines stay separate records', async () => {
        const before = (await hosted()).length;
        const zero = (o) => line({ customer_code: 'SUN', price_per_kg: 0, total: 0, ...o });
        const [a] = await enter(zero({ weight: 5 }));
        await hold(a);
        const [b] = await enter(zero({ weight: 7, bill_printed: 'N' }));
        api.syncNow({ headers: new Headers({ authorization: `Bearer ${token}` }), method: 'GET' });
        await idle();
        assert.notEqual(a.id, b.id);
        assert.equal((await hosted()).length, before + 2);
        assert.deepEqual([Number((await twin(a.id)).weight), Number((await twin(b.id)).weight)], [5, 7]);
        await refresh();
        assert.deepEqual(local().filter(x => x.customer_code === 'SUN').map(x => x.weight), [5, 7]);
        await call('PUT', `/sales/${a.id}`, line({ customer_code: 'SUN', weight: 5, price_per_kg: 200 }));
        await idle();
        const printed = await call('POST', '/sales/mark-printed', printBody([a.id], 'SUN'));
        assert.equal(printed.data.status, 'success');
        await call('DELETE', `/sales/${b.id}`); await idle();
    });

    await t.test('loans come from the server only, nothing of them is kept here', async () => {
        fault = (url) => (url.includes('loans') ? Response.json({ loans: [{ id: 1, amount: 5 }] }) : null);
        assert.equal((await call('GET', '/customers-loans/data')).data.loans.length, 1);
        fault = () => 'offline';
        assert.equal((await call('GET', '/customers-loans/data')).status, 503);
        fault = null;
        assert.ok(!db.all('SELECT key FROM cache').some(x => x.key.includes('loan')));
    });

    await t.test('printing moves exactly the bill: hosted has it, SQLite does not', async () => {
        const [other] = await enter(line({ customer_code: 'SUN' }));
        const [row] = local();
        const count = (await hosted()).length;
        await call('PUT', `/sales/${row.id}/given-amount`, { given_amount: 500, credit_transaction: 'Y' });
        const { data } = await call('POST', '/sales/mark-printed', printBody([row.id]));
        assert.equal(data.status, 'success');
        assert.ok(data.bill_no && data.print_token);
        assert.deepEqual(local().map(r => r.id), [other.id]);
        await idle();
        assert.equal((await hosted()).length, count); // the record saved by F5 is the one that is printed
        const sale = (await hosted()).find(s => s.bill_no === String(data.bill_no));
        assert.equal(sale.bill_printed, 'Y');
        assert.equal(Number(sale.weight), 11.3);
        assert.equal(Number(sale.total), 1130);
        assert.equal(Number(sale.given_amount), 500);
        assert.equal(sale.credit_transaction, 'Y');
        // The screen still knows the old id: a second print reuses the same number and record
        const again = await call('POST', '/sales/mark-printed', printBody([row.id]));
        assert.equal(again.data.bill_no, String(data.bill_no));
        assert.equal((await hosted()).filter(s => s.bill_no === String(data.bill_no)).length, 1);
        assert.equal((await call('POST', '/sales/confirm-print', { print_token: data.print_token })).data.status, 'success');
        await clearAll();
    });

    await t.test('lines typed just before printing go along with the print request', async () => {
        const [first] = await enter(line());
        const late = line({ weight: 3 });
        const { data } = await call('POST', '/sales/mark-printed', { ...printBody([first.id]), lines: [late] });
        assert.equal(data.status, 'success');
        assert.equal(data.results.length, 1);
        assert.equal(data.results[0].client_key, late.client_key);
        assert.ok(data.results[0].sale.id < LOCAL_ID_BASE);
        assert.equal((await hosted()).filter(s => s.bill_no === String(data.bill_no)).length, 2);
        assert.equal(local().length, 0);
        const retry = await call('POST', '/sales/mark-printed', { ...printBody([first.id]), lines: [late] });
        assert.equal(retry.data.bill_no, String(data.bill_no));
        assert.ok(retry.data.results[0].sale);
    });

    await t.test('no internet: nothing is lost, the bill can still be entered and held', async () => {
        fault = () => 'offline';
        const [sale] = await enter(line({ customer_code: 'B-2-6' }));
        assert.equal((await call('POST', '/sales/mark-printed', printBody([sale.id], 'B-2-6'))).status, 503);
        assert.equal((await call('POST', '/sales/mark-all-processed', { sales_ids: [sale.id] })).data.success, true);
        const list = (await call('GET', '/sales')).data;
        assert.ok(list.sales.some(s => s.id === sale.id) && list.sales.length > 1);
        const screen = (await call('GET', '/suppliers/screen?supplier=NIM')).data;
        assert.ok(screen.bill.details.some(d => d.id === sale.id));
        fault = null;
        assert.equal((await call('POST', '/sales/mark-printed', printBody([sale.id], 'B-2-6'))).data.status, 'success');
        assert.equal(local().length, 0);
    });

    await t.test('answer lost while printing: retry gives one bill, no duplicates', async () => {
        const before = (await hosted()).length;
        const sales = await enter(line(), line({ weight: 4 }));
        fault = (url) => (url.endsWith('mark-printed') ? 'lose-answer' : null);
        assert.equal((await call('POST', '/sales/mark-printed', printBody(sales.map(s => s.id)))).status, 503);
        fault = null;
        assert.equal(local().length, 2);
        const { data } = await call('POST', '/sales/mark-printed', printBody(sales.map(s => s.id)));
        assert.equal(data.status, 'success');
        assert.equal((await hosted()).length, before + 2);
        assert.equal(local().length, 0);
    });

    await t.test('answer lost, program closed: after a restart the bill is found on the server', async () => {
        const before = (await hosted()).length;
        const [sale] = await enter(line({ weight: 6.5 }));
        fault = (url) => (url.endsWith('mark-printed') ? 'lose-answer' : null);
        await call('POST', '/sales/mark-printed', printBody([sale.id]));
        fault = null;
        db.close(); db = openLocalDb(file); api = make();
        assert.equal(local()[0].sent, 1);
        await call('DELETE', `/sales/${sale.id}`).then(r => assert.equal(r.status, 200)); // now an ordinary (printed) hosted record
        assert.equal(local().length, 0);
        assert.equal((await hosted()).length, before);
    });

    await t.test('request that never arrived: the line can be edited again after a minute', async () => {
        const [sale] = await enter(line({ weight: 8 }));
        fault = (url) => (url.endsWith('mark-printed') ? 'timeout' : null);
        await call('POST', '/sales/mark-printed', printBody([sale.id]));
        fault = null;
        assert.equal((await call('PUT', `/sales/${sale.id}`, line({ weight: 9 }))).status, 423);
        db.run('UPDATE sales SET sent_at = sent_at - 61000');
        assert.equal((await call('PUT', `/sales/${sale.id}`, line({ weight: 9 }))).data.sales[0].weight, 9);
        await clearAll();
    });

    await t.test('server refuses the print after saving the lines: they are taken back', async () => {
        const before = (await hosted()).length;
        const sales = await enter(line({ weight: 2 }), line({ weight: 3 }));
        db.run("UPDATE sales SET item_code = 'GONE' WHERE id = ?", sales[1].id);
        const { data } = await call('POST', '/sales/mark-printed', printBody(sales.map(s => s.id)));
        assert.equal(data.status, 'lines_failed');
        assert.equal((await hosted()).length, before);
        assert.deepEqual(local().map(r => r.sent), [0, 0]);
        db.run("UPDATE sales SET item_code = 'TO'");
        assert.equal((await call('POST', '/sales/mark-printed', printBody(sales.map(s => s.id)))).data.status, 'success');
        assert.equal((await hosted()).length, before + 2);
    });

    await t.test('a server without `lines` support still works', async () => {
        const [sale] = await enter(line({ weight: 2.5 }));
        fault = (url, init) => (url.endsWith('mark-printed') && JSON.parse(init.body).lines
            ? new Response(JSON.stringify({ status: 'error', message: 'No sales IDs provided.' }), { status: 400 }) : null);
        const { data } = await call('POST', '/sales/mark-printed', printBody([sale.id]));
        fault = null;
        assert.equal(data.status, 'success');
        assert.equal(local().length, 0);
        assert.equal((await hosted()).filter(s => s.bill_no === String(data.bill_no)).length, 1);
    });

    await t.test('supplier bill shows and prints hosted and SQLite records together', async () => {
        const [a] = await enter(line({ supplier_code: 'PER', weight: 20 }));
        await call('POST', '/sales/mark-printed', printBody([a.id]));
        const [b] = await enter(line({ supplier_code: 'PER', weight: 5, customer_code: 'SUN' }));
        await call('POST', '/sales/mark-all-processed', { sales_ids: [b.id] });
        const { data } = await call('GET', '/suppliers/screen?supplier=PER');
        assert.ok(data.summary.unprinted.some(s => s.supplier_code === 'PER'));
        assert.deepEqual(data.bill.details.map(d => Number(d.SupplierTotal)), [1880, 470]);
        assert.ok(data.bill.profile);
        const same = (await call('GET', `/suppliers/screen?supplier=PER&summary_v=${data.summary_v}&bill_v=${data.bill_v}`)).data;
        assert.equal(same.bill, undefined);
        assert.equal(same.bill_v, data.bill_v);

        // Answer lost, then tried again: one number, no duplicates
        const body = { transaction_ids: data.bill.details.map(d => d.id), telephone_no: '', advance_amount: 0, supplier_code: 'PER', defer_sms: true };
        fault = (url) => (url.endsWith('mark-as-printed') ? 'lose-answer' : null);
        assert.equal((await call('POST', '/suppliers/mark-as-printed', body)).status, 503);
        fault = null;
        const printed = (await call('POST', '/suppliers/mark-as-printed', body)).data;
        assert.ok(printed.new_bill_no);
        await idle();
        assert.deepEqual(local().map(x => [x.id, x.bill_printed, x.supplier_bill_no]), [[b.id, 'N', printed.new_bill_no]]); // held customer bill
        assert.ok(!(await call('GET', '/suppliers/screen?supplier=PER')).data.bill.details.length);
        const lines = (await call('GET', `/suppliers/screen?supplier=PER&bill=${printed.new_bill_no}`)).data.bill.details;
        assert.deepEqual(lines.map(d => Number(d.weight)), [20, 5]);
        const moved = (await hosted()).filter(s => s.supplier_bill_no === printed.new_bill_no);
        assert.deepEqual(moved.map(s => s.bill_printed), ['Y', 'N']); // the customer bill is still unprinted
        assert.equal(moved[1].Processed, 'Y');
        assert.equal((await call('POST', '/sales/mark-printed', printBody([b.id], 'SUN'))).data.status, 'success');
    });

    await t.test('supplier bill refused by the server: the lines come back to SQLite', async () => {
        const before = (await hosted()).length;
        const [a] = await enter(line({ supplier_code: 'PER', weight: 1.5 }));
        const { status } = await call('POST', '/suppliers/mark-as-printed', { transaction_ids: [a.id], supplier_code: 'PER' }); // no advance_amount
        assert.equal(status, 422);
        assert.equal((await hosted()).length, before);
        assert.deepEqual(local().map(r => [r.id, r.sent]), [[a.id, 0]]);
        await clearAll();
    });

    await t.test('grams are dropped for the listed suppliers', async () => {
        const [a] = await enter(line({ supplier_code: 'SANJ', weight: 12.5 }));
        const { data } = await call('GET', '/suppliers/screen?supplier=SANJ');
        const mine = data.bill.details.find(d => d.id === a.id);
        assert.deepEqual([Number(mine.weight), Number(mine.SupplierTotal)], [12, 1200]);
        await clearAll();
    });

    await t.test('bulk edit changes records in both places', async () => {
        const [a] = await enter(line({ weight: 1.25 }));
        await call('POST', '/sales/mark-printed', printBody([a.id]));
        const [b] = await enter(line({ weight: 2.25 }));
        const { data } = await call('PUT', '/sales/bulk-update-supplier', { transaction_ids: [a.id, b.id], supplier_code: 'per' });
        assert.equal(data.updated_count, 2);
        assert.equal(local()[0].supplier_code, 'PER');
        assert.equal(local()[0].commission_amount, 6);
        const { hosted_id } = db.get('SELECT hosted_id FROM moved WHERE local_id = ?', a.id);
        assert.equal((await hosted()).find(s => s.id === hosted_id).supplier_code, 'PER');
        await clearAll();
    });

    await t.test('two cashiers on two computers share the bills', async () => {
        const refused = [];
        const share = await startShare({ code: 'ABCD-EFGH-JKMN', port: 47900, getApi: () => api, hello: () => ({ name: 'main' }), log: { warn: (...a) => refused.push(a), error: console.error } });
        const join = (code) => new RemoteApi({ code, host: '127.0.0.1', port: 47900, station: 'pc-second-1', confirmDayProcess: async () => false, log: quiet });
        const second = join('abcdefghjkmn');
        const other = (method, url, data) => callOn(second, method, url, data);
        const ids = (answer) => answer.data.sales.map(s => s.id);
        const has = async (ask, id) => ids(await ask('GET', '/sales')).includes(id);

        assert.equal((await callOn(join('WRONGWRONG12'), 'GET', '/sales')).status, 503);
        assert.equal(refused.length, 1);

        // Both type at the same moment: each sees only the bill on its own screen
        const [mine, theirs] = await Promise.all([enter(line()), other('POST', '/sales/bulk-store', { lines: [line({ customer_code: 'SUN', weight: 4 })] })]);
        const a = mine[0].id;
        const b = theirs.data.results[0].sale.id;
        assert.deepEqual([await has(call, a), await has(call, b), await has(other, a), await has(other, b)], [true, false, false, true]);

        // Held bills are on both lists, and either computer can change and print them
        await other('POST', '/sales/mark-all-processed', { sales_ids: [b] }); await idle();
        assert.equal(await has(call, b), true);
        assert.equal((await call('PUT', `/sales/${b}`, line({ customer_code: 'SUN', weight: 6 }))).data.success, true);
        assert.equal(Number((await other('GET', '/sales')).data.sales.find(s => s.id === b).weight), 6);

        // Both print at the same moment, and both print the same held bill
        const [p1, p2, p3] = await Promise.all([call('POST', '/sales/mark-printed', printBody([a])), other('POST', '/sales/mark-printed', printBody([b], 'SUN')), call('POST', '/sales/mark-printed', printBody([b], 'SUN'))]);
        assert.notEqual(String(p1.data.bill_no), String(p2.data.bill_no));
        assert.equal(String(p2.data.bill_no), String(p3.data.bill_no));
        assert.equal((await hosted()).filter(s => s.bill_no === String(p2.data.bill_no)).length, 1);
        assert.equal(local().length, 0);

        // A supplier bill takes a line that is still being typed on the other computer: it stays off this screen
        const [typing] = (await other('POST', '/sales/bulk-store', { lines: [line({ supplier_code: 'PER', weight: 3 })] })).data.results.map(r => r.sale);
        const supplier = (await call('GET', '/suppliers/screen?supplier=PER')).data.bill.details;
        assert.ok(supplier.some(d => d.id === typing.id));
        await call('POST', '/suppliers/mark-as-printed', { transaction_ids: supplier.map(d => d.id), telephone_no: '', advance_amount: 0, supplier_code: 'PER', defer_sms: true });
        const { hosted_id } = db.get('SELECT hosted_id FROM sales WHERE id = ?', typing.id);
        assert.deepEqual([await has(call, hosted_id), await has(other, hosted_id), await has(call, typing.id), await has(other, typing.id)], [false, false, false, true]);
        await other('DELETE', `/sales/${typing.id}`); await idle();

        // Day process on the second computer asks there
        await enter(line());
        assert.equal((await other('POST', '/sales/process-day', { date: '2026-12-31' })).status, 409);
        await clearAll();

        second.close(); share.close(); share.closeAllConnections();
        assert.equal((await other('GET', '/sales')).status, 503);
    });

    await t.test('a line sent by another login is not judged with a limited login', async () => {
        const [sale] = await enter(line({ weight: 7.5 }));
        fault = (url) => (url.endsWith('mark-printed') ? 'lose-answer' : null);
        await call('POST', '/sales/mark-printed', printBody([sale.id]));
        fault = null;
        db.run('UPDATE sales SET sent_at = sent_at - 61000');
        const admin = token;
        token = 'limited';
        db.run('INSERT INTO logins(token_hash, user, at) VALUES (?, ?, 1)', api.tokenHash(token), JSON.stringify({ user_id: 'other', role: 'User' }));
        await call('DELETE', `/sales/${sale.id}`).then(r => assert.equal(r.status, 423));
        token = admin;
        assert.equal(local()[0].sent, 1);
        assert.equal((await call('POST', '/sales/mark-printed', printBody([sale.id]))).data.status, 'success');
    });

    await t.test('day process takes held bills along, asks first and leaves the bill being typed', async () => {
        const [held] = await enter(line({ weight: 71 }));
        await hold(held);
        await enter(line());
        api.confirmDayProcess = async () => false;
        assert.equal((await call('POST', '/sales/process-day', { date: '2026-12-31' })).status, 409);
        api.confirmDayProcess = async () => true;
        assert.equal((await call('POST', '/sales/process-day', { date: '2026-12-31' })).data.success, true);
        assert.equal((await hosted()).length, 0);
        assert.equal(local().length, 1); // still being typed
    });
    db.close();
});
