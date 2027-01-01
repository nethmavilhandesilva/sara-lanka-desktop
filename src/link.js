// Two computers, one set of bills: the main computer keeps the SQLite file and answers the second one
// over the shop's own network. The connection is encrypted (TLS) with a key made from the pairing code,
// so a computer without the code can neither read nor send anything.
const crypto = require('node:crypto');
const https = require('node:https');
const net = require('node:net');
const os = require('node:os');

const PORT = 47815;
const IDENTITY = 'sara-lanka-desktop';
const TLS = { ciphers: 'ECDHE-PSK-CHACHA20-POLY1305', minVersion: 'TLSv1.2', maxVersion: 'TLSv1.2' };
const TIMEOUT_MS = 130000; // longer than the slowest request of the main computer
const LETTERS = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
const PASSED_HEADERS = ['authorization', 'accept', 'content-type', 'x-csrf-token'];

const json = (data, status = 200) => new Response(JSON.stringify(data), { status, headers: { 'Content-Type': 'application/json' } });
const newCode = () => Array.from({ length: 12 }, () => LETTERS[crypto.randomInt(LETTERS.length)]).join('').replace(/(.{4})(?=.)/g, '$1-');
const keyOf = (code) => crypto.scryptSync(String(code).toUpperCase().replace(/[^A-Z0-9]/g, ''), IDENTITY, 32);

const ownAddresses = () => Object.values(os.networkInterfaces()).flat().filter(a => a.family === 'IPv4' && !a.internal).map(a => a.address);

/** Main computer: answers the second computer. getApi() is the LocalApi in use, hello() describes this computer. */
function startShare({ code, getApi, hello, log, port = PORT }) {
    const key = keyOf(code);
    const server = https.createServer({ ...TLS, pskCallback: (_socket, identity) => (identity === IDENTITY ? key : null) }, async (req, res) => {
        try {
            const url = new URL(req.url, 'http://main');
            const station = String(req.headers['x-station'] || '');
            if (!/^[a-z0-9-]{8,60}$/.test(station) || station === 'main') { res.writeHead(400).end(); return; }
            const api = getApi();
            let answer;
            if (url.pathname === '/link/hello') answer = json(hello());
            else if (!api) answer = json({ message: 'The main computer is not set up yet.' }, 503);
            else if (url.pathname === '/link/status') answer = json({ localCount: api.localCount(), unsentCount: api.unsentCount() });
            else {
                const chunks = [];
                for await (const chunk of req) chunks.push(chunk);
                const raw = Buffer.concat(chunks);
                const headers = new Headers();
                for (const name of [...PASSED_HEADERS, 'x-day-confirmed']) if (req.headers[name]) headers.set(name, req.headers[name]);
                const request = { method: req.method, headers, arrayBuffer: async () => raw };
                answer = url.pathname.startsWith('/api/')
                    ? await api.handle(request, url.pathname.slice('/api'.length), url.search, station)
                    : await api.passThrough({ method: req.method, headers, search: url.search }, url.pathname, '');
            }
            res.writeHead(answer.status, Object.fromEntries(answer.headers));
            if (answer.body) for await (const chunk of answer.body) res.write(chunk);
            res.end();
        } catch (error) {
            log.error('Second computer:', req.method, req.url, error);
            if (!res.headersSent) res.writeHead(503, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify({ message: 'The main computer could not answer.' }));
        }
    });
    server.on('tlsClientError', (error) => log.warn('Second computer refused (wrong code?):', error.message.slice(0, 120)));
    return new Promise((resolve, reject) => {
        server.once('error', reject);
        server.listen(port, '0.0.0.0', () => { server.off('error', reject); server.on('error', e => log.error(e)); resolve(server); });
    });
}

/** Second computer: same methods as LocalApi, answered by the main computer */
class RemoteApi {
    constructor({ code, host, port = PORT, station, confirmDayProcess, onHost = () => { }, log }) {
        Object.assign(this, { host, port, station, confirmDayProcess, onHost, log });
        this.key = keyOf(code);
        this.agent = new https.Agent({ keepAlive: true, maxSockets: 8 });
        this.lastSearch = 0;
    }

    request(path, { method = 'GET', headers = {}, body, host = this.host, timeout = TIMEOUT_MS, agent = this.agent } = {}) {
        return new Promise((resolve, reject) => {
            const req = https.request({
                ...TLS, host, port: this.port, path, method, agent, timeout,
                pskCallback: () => ({ psk: this.key, identity: IDENTITY }), checkServerIdentity: () => undefined, // the key itself proves who answers
                headers: { ...headers, 'x-station': this.station, ...(body?.length && { 'content-length': body.length }) },
            }, (res) => {
                const chunks = [];
                res.on('data', c => chunks.push(c));
                res.on('error', reject);
                res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, body: Buffer.concat(chunks) }));
            });
            req.on('timeout', () => req.destroy(new Error('timeout')));
            req.on('error', reject);
            req.end(body?.length ? body : undefined);
        });
    }

    async send(path, options) {
        try {
            if (!this.host) throw new Error('not found yet');
            const { status, headers, body } = await this.request(path, options);
            const out = new Headers();
            for (const name of ['content-type', 'content-disposition', 'cache-control', 'last-modified', 'etag']) if (headers[name]) out.set(name, headers[name]);
            return new Response([204, 304].includes(status) ? null : body, { status, headers: out });
        } catch (error) {
            this.log.warn('Main computer:', error.message);
            this.searchAgain();
            return json({
                message: 'ප්‍රධාන පරිගණකය සම්බන්ධ නොවේ. එය ක්‍රියාත්මකදැයි බලන්න. / The main computer does not answer. Check that it is on, that the program is open there, and that both computers are on the same network.',
                error: 'The main computer does not answer.',
            }, 503);
        }
    }

    async handle(request, path, search = '') {
        const body = ['GET', 'HEAD'].includes(request.method) ? undefined : Buffer.from(await request.arrayBuffer());
        const headers = this.headersOf(request);
        const send = (extra) => this.send(`/api${path}${search}`, { method: request.method, headers: { ...headers, ...extra }, body });
        const answer = await send();
        if (path !== '/sales/process-day' || answer.status !== 409) return answer;
        const data = await answer.json();
        if (!data.unprinted) return json(data, 409);
        if (await this.confirmDayProcess(data.unprinted)) return send({ 'x-day-confirmed': '1' });
        return json({ success: false, message: 'Day process cancelled: hold (F5) or print the open bills first.' }, 409);
    }

    passThrough(req, path) { return this.send(`${path}${req.search || ''}`, { method: req.method, headers: this.headersOf(req) }); }

    headersOf(request) {
        return Object.fromEntries(PASSED_HEADERS.map(name => [name, request.headers.get(name)]).filter(([, value]) => value));
    }

    async status() { return JSON.parse((await this.request('/link/status', { timeout: 5000 })).body); }

    async hello(host) {
        const { status, body } = await this.request('/link/hello', { host, timeout: 4000, agent: false });
        if (status !== 200) throw new Error(`status ${status}`);
        return JSON.parse(body);
    }

    /** The main computer's address can change (router restart): look for it again, at most every 30 seconds */
    searchAgain() {
        if (Date.now() - this.lastSearch < 30000) return;
        this.lastSearch = Date.now();
        this.find().catch(() => { });
    }

    /** Looks for the main computer that has this pairing code on the networks of this computer */
    async find(addresses = ownAddresses()) {
        const own = new Set(addresses);
        const nearby = [...new Set(addresses.flatMap(a => { const base = a.slice(0, a.lastIndexOf('.')); return Array.from({ length: 254 }, (_, i) => `${base}.${i + 1}`); }))];
        const candidates = [this.host, ...nearby].filter((a, i, all) => a && all.indexOf(a) === i && !own.has(a));
        let found = null;
        const worker = async () => {
            while (!found && candidates.length) {
                const host = candidates.shift();
                if (!(await isOpen(host, this.port))) continue;
                const hello = await this.hello(host).catch(() => null);
                if (hello && !found) found = { host, ...hello };
            }
        };
        await Promise.all(Array.from({ length: 64 }, worker));
        if (found) { this.host = found.host; this.onHost(found.host); }
        return found;
    }

    close() { this.agent.destroy(); }
}

const isOpen = (host, port) => new Promise((resolve) => {
    const socket = net.connect({ host, port });
    const done = (open) => { socket.destroy(); resolve(open); };
    socket.setTimeout(1500, () => done(false));
    socket.once('connect', () => done(true)).once('error', () => done(false));
});

module.exports = { startShare, RemoteApi, newCode, ownAddresses, PORT };
