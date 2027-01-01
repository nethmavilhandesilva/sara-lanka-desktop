// "program --smoke-test=result.txt": starts the finished program without a server and checks the parts that can
// break in a build. GitHub runs it on real Windows and Mac computers before a version is published.
const { app, BrowserWindow } = require('electron');
const fs = require('node:fs');
const { LocalApi } = require('./localApi');
const { startShare, RemoteApi } = require('./link');

async function run({ file, origin, useApi, openLocalDb }) {
    const steps = [];
    const finish = (error) => {
        fs.writeFileSync(file, `${steps.join('\n')}\n${error ? `FAILED ${error.stack || error}` : 'PASSED'}\n`);
        app.exit(error ? 1 : 0);
    };
    setTimeout(() => finish(new Error('timeout')), 60000);
    try {
        const user = { user_id: 'smoke', role: 'User' };
        const lists = { '/api/login': { token: 't', user }, '/api/items': [{ no: 'A', bag_real_price: 1 }], '/api/supplier-commissions': [], '/api/settings': { value: '2026-01-01' } };
        const fetch = async (url) => {
            const answer = lists[new URL(url).pathname];
            if (!answer) throw new Error('net::ERR_INTERNET_DISCONNECTED');
            return new Response(JSON.stringify(answer), { headers: { 'Content-Type': 'application/json' } });
        };
        const api = new LocalApi({ db: openLocalDb(), backendUrl: 'https://smoke.invalid', fetch, log: console });
        useApi(api);
        const call = async (target, method, path, data) => (await target.handle(new Request(`http://x${path}`, { method, headers: { Authorization: 'Bearer t' }, ...(data && { body: JSON.stringify(data) }) }), path)).json();

        await call(api, 'POST', '/login', {});
        const line = { client_key: '1', supplier_code: 'S', customer_code: 'C', item_code: 'A', item_name: 'A', weight: 5, price_per_kg: 10, total: 50, packs: 1, bill_printed: 'N' };
        const { results } = await call(api, 'POST', '/sales/bulk-store', { lines: [line] });
        if (results[0].sale.weight !== 4) throw new Error('SQLite line was not saved correctly');
        steps.push('SQLite: ok');

        const server = await startShare({ code: 'ABCDEFGHJKMN', port: 47899, getApi: () => api, hello: () => ({}), log: console });
        const second = new RemoteApi({ code: 'ABCD-EFGH-JKMN', host: '127.0.0.1', port: 47899, station: 'pc-smoke-test', log: console });
        if ((await call(second, 'GET', '/sales')).sales.length !== 1) throw new Error('The second computer does not see the line');
        second.close(); server.close(); server.closeAllConnections();
        steps.push('Two computers: ok');

        const window = new BrowserWindow({ show: false, width: 1200, height: 800 });
        const problems = [];
        window.webContents.on('render-process-gone', (_event, details) => finish(new Error(`The screen crashed: ${details.reason}`)));
        window.webContents.on('console-message', (event) => { if (event.level === 'error') problems.push(event.message); });
        await window.loadURL(`${origin}/login`);
        const wait = (test) => window.webContents.executeJavaScript(`new Promise((ok, no) => { const end = Date.now() + 20000; const look = () => (${test}) ? ok(true) : Date.now() > end ? no(new Error('not shown')) : setTimeout(look, 200); look(); })`);
        await wait("document.querySelector('#lp-user')").catch((e) => { throw new Error(`Login screen ${e.message}. ${problems.join(' | ')}`); });
        steps.push('Login screen: ok');
        await window.webContents.executeJavaScript(`localStorage.token = 't'; localStorage.user = JSON.stringify(${JSON.stringify(user)})`);
        await window.loadURL(`${origin}/sales`);
        await wait("[...document.querySelectorAll('button')].some(b => b.textContent.trim() === 'C')").catch((e) => { throw new Error(`The unprinted bill on the billing screen ${e.message}. ${problems.join(' | ')}`); });
        steps.push('Billing screen: ok');
        await window.webContents.getPrintersAsync();
        steps.push('Printer list: ok');
        finish();
    } catch (error) { finish(error); }
}

module.exports = { run };
