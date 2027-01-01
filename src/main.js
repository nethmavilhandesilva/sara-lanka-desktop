// Desktop shell: shows the web screens (ui/) in a window and answers their API calls through LocalApi.
const { app, BrowserWindow, Menu, dialog, net, powerSaveBlocker, protocol, shell } = require('electron');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { openLocalDb } = require('./localDb');
const { LocalApi } = require('./localApi');
const { startShare, RemoteApi, newCode, ownAddresses, PORT } = require('./link');
const { createUpdater } = require('./updater');

const APP_NAME = 'Sara Lanka Desktop';
const ORIGIN = 'app://sara-lanka';
const UI_DIR = path.join(__dirname, '..', 'ui');
const SERVERS = {
    'upload.lk (Sara Lanka)': 'https://upload.lk/Sara-Lanka-Backend',
    'goviraju.lk (Shantha)': 'https://goviraju.lk/shantha_backend/public',
};
const MIME = {
    '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml',
    '.png': 'image/png', '.jpg': 'image/jpeg', '.ico': 'image/x-icon', '.json': 'application/json', '.woff': 'font/woff', '.woff2': 'font/woff2', '.ttf': 'font/ttf',
};

app.setName(APP_NAME);
const smokeFile = process.argv.find(a => a.startsWith('--smoke-test='))?.slice('--smoke-test='.length); // see smoke.js
if (smokeFile) app.setPath('userData', fs.mkdtempSync(path.join(require('node:os').tmpdir(), 'sara-lanka-smoke-')));
else if (process.env.SARA_LANKA_DATA) app.setPath('userData', process.env.SARA_LANKA_DATA); // used by the tests
protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true, corsEnabled: true, stream: true } }]);

let window = null;
let api = null;
let db = null;
let config = {};
let share = null;      // the running connection for the second computer
let awake = null;
let updater = null;
const printPages = new Map();
let printChain = Promise.resolve();

const dataFile = (...parts) => path.join(app.getPath('userData'), ...parts);
const jsonAnswer = (data, status = 200) => new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } });

// ---------------------------------------------------------------- log, settings, database

const writeLog = (level, args) => {
    try {
        const file = dataFile('desktop.log');
        if (fs.existsSync(file) && fs.statSync(file).size > 2_000_000) fs.renameSync(file, `${file}.old`);
        fs.appendFileSync(file, `${new Date().toISOString()} ${level} ${args.map(a => a?.stack || String(a)).join(' ')}\n`);
    } catch { /* logging must never stop the app */ }
};
const log = { warn: (...args) => writeLog('WARN', args), error: (...args) => writeLog('ERROR', args) };

const readConfig = () => {
    try { return JSON.parse(fs.readFileSync(dataFile('config.json'), 'utf8')); } catch { return {}; }
};
const saveConfig = (changes) => {
    config = { ...config, ...changes };
    fs.writeFileSync(dataFile('config.json'), JSON.stringify(config, null, 2));
};

/** Every server has its own SQLite file, so bills can never go to another shop's database */
const openServer = (backendUrl) => {
    db?.close();
    const name = backendUrl.replace(/^https?:\/\//, '').replace(/[^a-z0-9]+/gi, '-').replace(/^-|-$/g, '').toLowerCase();
    db = openLocalDb(dataFile(`local-records-${name}.sqlite`));
    backUp(name);
    api = new LocalApi({ db, backendUrl, fetch: (url, options) => net.fetch(url, options), confirmDayProcess, log });
};

/** This computer is the second cashier: the main computer does everything, only the screens run here */
const openMainComputer = () => {
    api = new RemoteApi({ code: config.joinCode, host: config.mainHost, port: config.port || PORT, station: config.station, confirmDayProcess, log, onHost: (mainHost) => saveConfig({ mainHost }) });
    return api;
};

const startSharing = async () => {
    await stopSharing();
    share = await startShare({
        code: config.shareCode, log, getApi: () => (api instanceof LocalApi ? api : null), port: config.port || PORT,
        hello: () => ({ name: require('node:os').hostname(), version: app.getVersion() }),
    });
    awake = powerSaveBlocker.start('prevent-app-suspension'); // the second cashier needs this computer awake
};
const stopSharing = async () => {
    if (awake !== null) powerSaveBlocker.stop(awake);
    awake = null;
    const server = share;
    share = null;
    if (server) await new Promise(resolve => { server.close(resolve); server.closeAllConnections(); });
};

/** One copy a day, the last 7 are kept */
const backUp = (name) => {
    try {
        const folder = dataFile('backups');
        fs.mkdirSync(folder, { recursive: true });
        const file = path.join(folder, `${name}-${new Date().toLocaleDateString('en-CA')}.sqlite`);
        if (!fs.existsSync(file)) db.backupTo(file);
        fs.readdirSync(folder).filter(f => f.startsWith(`${name}-`)).sort().slice(0, -7).forEach(f => fs.unlinkSync(path.join(folder, f)));
    } catch (error) { log.error('Backup failed:', error); }
};

const confirmDayProcess = async (count) => {
    const { response } = await dialog.showMessageBox(window, {
        type: 'warning', title: APP_NAME, buttons: ['Cancel', 'Continue'], defaultId: 0, cancelId: 0, noLink: true,
        message: `වාර්තා ${count} ක් තවම මෙම පරිගණකයේ පමණක් ඇත.`,
        detail: `${count} bill line(s) are only on this computer: bills still being typed, or held bills the server did not take yet.\nThey will NOT be part of this day's report and history. Press F5 on open bills first, or continue and keep them for the next day.`,
    });
    return response === 1;
};

// ---------------------------------------------------------------- app:// addresses

const serveFile = async (pathname) => {
    let file = path.join(UI_DIR, path.normalize(decodeURIComponent(pathname)));
    if (!file.startsWith(UI_DIR + path.sep) || !path.extname(file) || !fs.existsSync(file)) {
        if (pathname.startsWith('/assets/')) return new Response('Not found', { status: 404 });
        file = path.join(UI_DIR, 'index.html'); // a screen address such as /sales
    }
    return new Response(await fs.promises.readFile(file), { headers: { 'Content-Type': MIME[path.extname(file).toLowerCase()] || 'application/octet-stream' } });
};

const handleRequest = async (request) => {
    const url = new URL(request.url);
    const { pathname, search } = url;
    if (pathname.startsWith('/desktop/')) return handleDesktop(request, pathname.slice('/desktop/'.length));
    if (!api) return Response.redirect(`${ORIGIN}/desktop/setup`, 302);
    if (pathname.startsWith('/backend/api/')) return api.handle(request, pathname.slice('/backend/api'.length), search);
    if (pathname.startsWith('/backend/')) {
        return api.passThrough({ method: request.method, headers: request.headers, search }, pathname.slice('/backend'.length), '')
            .catch(() => new Response('', { status: 503 })); // pictures while offline
    }
    return serveFile(pathname);
};

const handleDesktop = async (request, action) => {
    if (action === 'setup' && request.method === 'GET') {
        return new Response(await fs.promises.readFile(path.join(__dirname, 'setup.html')), { headers: { 'Content-Type': MIME['.html'] } });
    }
    if (action === 'page.css') return new Response(await fs.promises.readFile(path.join(__dirname, 'page.css')), { headers: { 'Content-Type': MIME['.css'] } });
    if (action === 'inject.js') return new Response(await fs.promises.readFile(path.join(__dirname, 'inject.js')), { headers: { 'Content-Type': MIME['.js'] } });
    if (action.startsWith('page/')) return new Response(printPages.get(action) || '', { headers: { 'Content-Type': MIME['.html'] } });
    if (action === 'servers') return jsonAnswer({ servers: SERVERS, current: (config.role !== 'second' && config.backendUrl) || null });
    if (action === 'setup' && request.method === 'POST') return chooseServer(await request.json());
    if (action === 'join') return joinMainComputer(await request.json());
    if (action === 'share' && request.method === 'GET') return new Response(await fs.promises.readFile(path.join(__dirname, 'share.html')), { headers: { 'Content-Type': MIME['.html'] } });
    if (action === 'share') return changeSharing(await request.json());
    if (action === 'share-state') return jsonAnswer({ on: !!share, code: config.shareCode || '', addresses: ownAddresses(), isMain: api instanceof LocalApi });
    if (action === 'print') {
        const job = printChain.then(async () => printBill(await request.text()));
        printChain = job.catch(() => { });
        return jsonAnswer(await job.catch(error => ({ ok: false, error: error.message })));
    }
    if (action === 'refocus') {
        // Windows: after an alert the text boxes do not take the keyboard until the window is focused again
        if (process.platform === 'win32' && window?.isFocused()) { window.blur(); window.focus(); }
        return jsonAnswer({ ok: true });
    }
    return new Response('Not found', { status: 404 });
};

const clearLogin = () => window.webContents.session.clearStorageData({ storages: ['localstorage'] });

const changeSharing = async ({ on }) => {
    if (!(api instanceof LocalApi)) return jsonAnswer({ error: 'This is the second computer.' }, 422);
    try {
        if (on) {
            saveConfig({ shareCode: config.shareCode || newCode() });
            await startSharing();
        } else await stopSharing();
        saveConfig({ sharing: !!on });
        return jsonAnswer({ ok: true });
    } catch (error) {
        log.error('Sharing:', error);
        return jsonAnswer({ error: `The connection could not be started: ${error.message}` }, 500);
    }
};

const joinMainComputer = async ({ code, host }) => {
    if (String(code || '').replace(/[^a-z0-9]/gi, '').length !== 12) return jsonAnswer({ error: 'The code has 12 letters and numbers. It is shown on the main computer.' }, 422);
    // Bills typed here before would no longer be shown anywhere
    const waiting = api instanceof LocalApi ? api.unsentCount() : 0;
    if (waiting) return jsonAnswer({ error: `${waiting} line(s) are only on this computer. Hold (F5), print or delete them first.` }, 422);
    const station = config.station || `pc-${crypto.randomUUID()}`;
    const remote = new RemoteApi({ code, host: String(host || '').trim() || undefined, port: config.port || PORT, station, confirmDayProcess, log });
    const found = await remote.find();
    remote.close();
    if (!found) return jsonAnswer({ error: 'The main computer was not found. Check the code, that the connection is switched on there, that Windows Firewall allows it, and that both computers are on the same network.' }, 422);
    await stopSharing();
    api?.close?.();
    db?.close();
    db = null;
    saveConfig({ role: 'second', joinCode: code, mainHost: found.host, station, sharing: false });
    openMainComputer();
    await clearLogin();
    buildMenu();
    return jsonAnswer({ ok: true });
};

const chooseServer = async ({ backendUrl }) => {
    let url;
    try { url = new URL(String(backendUrl).trim()); } catch { return jsonAnswer({ error: 'Please enter a full address, for example https://example.com/backend' }, 422); }
    const isLocal = ['localhost', '127.0.0.1'].includes(url.hostname);
    if (url.protocol !== 'https:' && !isLocal) return jsonAnswer({ error: 'The address must start with https://' }, 422);
    const address = url.href.replace(/\/+$/, '').replace(/\/api$/, '');
    try {
        // Asking for a protected list without a login: the right server answers 401 in JSON
        const answer = await net.fetch(`${address}/api/settings`, { headers: { Accept: 'application/json' }, signal: AbortSignal.timeout(20000) });
        if (answer.status !== 401 || !(answer.headers.get('content-type') || '').includes('json')) {
            return jsonAnswer({ error: `This address answers, but it is not the billing backend (status ${answer.status}).` }, 422);
        }
    } catch (error) {
        return jsonAnswer({ error: `No answer from this address: ${error.message}` }, 422);
    }
    const changed = config.backendUrl !== address || config.role === 'second';
    api?.close?.();
    openServer(address);
    saveConfig({ role: 'main', backendUrl: address });
    if (changed) await clearLogin();
    buildMenu();
    return jsonAnswer({ ok: true });
};

// ---------------------------------------------------------------- printing

/** Prints a bill: straight to the printer, or with the Windows print window when that is chosen in the menu */
const printBill = async (html) => {
    const page = `page/${Date.now()}`;
    printPages.set(page, html);
    const printWindow = new BrowserWindow({ show: false, webPreferences: { sandbox: true } });
    try {
        await printWindow.loadURL(`${ORIGIN}/desktop/${page}`);
        await printWindow.webContents.executeJavaScript('document.fonts.ready.then(() => true)');
        const printers = await printWindow.webContents.getPrintersAsync();
        const chosen = printers.find(p => p.name === config.printerName);
        const silent = config.printMode !== 'dialog';
        if (silent && !printers.length) return { ok: false, error: 'No printer is installed on this computer.' };
        if (silent && config.printerName && !chosen) return { ok: false, error: `The chosen printer "${config.printerName}" was not found.` };
        return await new Promise(resolve => printWindow.webContents.print({
            silent, printBackground: true, margins: { marginType: 'none' }, ...(chosen ? { deviceName: chosen.name } : {}), usePrinterDefaultPageSize: true,
        }, (ok, reason) => resolve({ ok: ok || /cancel/i.test(reason || ''), error: reason })));
    } finally {
        printPages.delete(page);
        printWindow.destroy();
    }
};

// ---------------------------------------------------------------- window and menu

const buildMenu = async () => {
    if (!window) return;
    const printers = await window.webContents.getPrintersAsync().catch(() => []);
    const isDialog = config.printMode === 'dialog';
    const choose = (changes) => () => { saveConfig(changes); buildMenu(); };
    if (!window) return;
    const isMac = process.platform === 'darwin';
    const isSecond = config.role === 'second';
    Menu.setApplicationMenu(Menu.buildFromTemplate([
        ...(isMac ? [{ role: 'appMenu' }] : []), // the menu with the program's name: About, Hide, Quit
        {
            label: isMac ? 'Desktop' : '&Desktop',
            submenu: [
                {
                    label: 'Unprinted lines...',
                    click: async () => {
                        const status = await Promise.resolve(!api ? { localCount: 0, unsentCount: 0 } : isSecond ? api.status() : { localCount: api.localCount(), unsentCount: api.unsentCount() }).catch(() => null);
                        dialog.showMessageBox(window, {
                            type: 'info', title: APP_NAME, message: status ? `${status.localCount} unprinted bill line(s) in SQLite` : 'The main computer does not answer.',
                            detail: `${status ? `Not in the hosted database yet: ${status.unsentCount}\n` : ''}${isSecond ? `Second computer. Main computer: ${config.mainHost}` : `Server: ${config.backendUrl || '-'}`}\nData folder: ${app.getPath('userData')}\nVersion: ${app.getVersion()}`,
                        });
                    },
                },
                ...(isSecond ? [] : [{ label: 'Two cashiers: connect a second computer...', enabled: !!api, click: () => window.loadURL(`${ORIGIN}/desktop/share`) }]),
                { label: 'Open data folder', click: () => shell.openPath(app.getPath('userData')) },
                { label: 'Change server or main computer...', click: () => window.loadURL(`${ORIGIN}/desktop/setup`) },
                { type: 'separator' }, updater.menuItem(), { type: 'separator' }, { role: 'quit' },
            ],
        },
        {
            label: isMac ? 'Printer' : '&Printer',
            submenu: [
                { label: 'Print bills straight away', type: 'radio', checked: !isDialog, click: choose({ printMode: 'direct' }) },
                { label: isMac ? 'Show the print window' : 'Show the Windows print window', type: 'radio', checked: isDialog, click: choose({ printMode: 'dialog' }) },
                { type: 'separator' },
                { label: isMac ? 'Default printer of this Mac' : 'Windows default printer', type: 'radio', checked: !config.printerName, click: choose({ printerName: '' }) },
                ...printers.map(p => ({ label: p.displayName || p.name, type: 'radio', checked: config.printerName === p.name, click: choose({ printerName: p.name }) })),
                { type: 'separator' },
                { label: 'Refresh printer list', click: buildMenu },
            ],
        },
        { label: isMac ? 'Edit' : '&Edit', submenu: [{ role: 'undo' }, { role: 'redo' }, { type: 'separator' }, { role: 'cut' }, { role: 'copy' }, { role: 'paste' }, { role: 'selectAll' }] },
        { label: isMac ? 'View' : '&View', submenu: [{ role: 'zoomIn' }, { role: 'zoomOut' }, { role: 'resetZoom' }, { type: 'separator' }, { role: 'togglefullscreen' }, { role: 'toggleDevTools' }] },
    ]));
};

// Links to other sites open in the normal browser, never inside the app
const openOutside = (url) => { if (/^(https?|mailto|tel):/i.test(url)) shell.openExternal(url); };
app.on('web-contents-created', (_event, contents) => {
    contents.on('will-navigate', (event) => {
        if (event.url.startsWith(`${ORIGIN}/`)) return;
        event.preventDefault();
        openOutside(event.url);
    });
    contents.setWindowOpenHandler(({ url }) => {
        // Report and print windows
        if (!url || url === 'about:blank' || url.startsWith(`${ORIGIN}/`) || url.startsWith('blob:')) return { action: 'allow', overrideBrowserWindowOptions: { autoHideMenuBar: true } };
        openOutside(url);
        return { action: 'deny' };
    });
});

const createWindow = () => {
    window = new BrowserWindow({
        width: 1366, height: 768, show: false, title: APP_NAME, icon: path.join(__dirname, '..', 'build', 'icon.png'),
        webPreferences: { sandbox: true, contextIsolation: true, nodeIntegration: false, spellcheck: false },
    });
    window.once('ready-to-show', () => { window.maximize(); window.show(); });
    window.on('closed', () => { window = null; });
    window.loadURL(api ? `${ORIGIN}/sales` : `${ORIGIN}/desktop/setup`);
    buildMenu();
};

if (!smokeFile && !app.requestSingleInstanceLock()) {
    app.quit(); // two copies would share one SQLite file
} else {
    app.on('second-instance', () => { if (window) { if (window.isMinimized()) window.restore(); window.focus(); } });
    app.on('window-all-closed', () => app.quit());
    app.on('will-quit', () => db?.close());
    app.whenReady().then(() => {
        config = readConfig();
        protocol.handle('app', handleRequest);
        if (smokeFile) return require('./smoke').run({ file: smokeFile, origin: ORIGIN, useApi: (value) => { api = value; }, openLocalDb: () => openLocalDb(dataFile('smoke.sqlite')) });
        if (config.role === 'second') openMainComputer();
        else if (config.backendUrl) {
            openServer(config.backendUrl);
            if (config.sharing) {
                startSharing().catch((error) => {
                    log.error('Sharing:', error);
                    dialog.showErrorBox(APP_NAME, `The second computer cannot connect.\n\n${error.message}`);
                });
            }
        }
        updater = createUpdater({ log, changed: () => buildMenu(), dataFolder: app.getPath('userData') });
        createWindow();
        updater.start();
    }).catch((error) => {
        log.error(error);
        dialog.showErrorBox(APP_NAME, `The program could not start.\n\n${error.message}`);
        app.exit(1);
    });
}
