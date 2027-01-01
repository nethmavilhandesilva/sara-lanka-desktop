// New versions come from the GitHub releases of the repository named in package.json. They are downloaded
// in the background and installed when the program is closed, so a cashier is never interrupted.
const { app, net, dialog } = require('electron');
const { spawn } = require('node:child_process');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { updates } = require('../package.json');

const CHECK_EVERY_MS = 2 * 3600 * 1000;

function createUpdater({ log, changed, dataFolder }) {
    let state = { status: 'idle' }; // idle | checking | downloading | ready | error
    let installer = null;
    let restarting = false;
    const set = (next) => { state = next; changed(); };

    const check = async (byUser = false) => {
        if (!installer || ['checking', 'downloading'].includes(state.status)) return;
        if (state.status === 'ready') { if (byUser) ask(); return; }
        set({ status: 'checking' });
        try {
            const version = await installer.fetchNew((v) => set({ status: 'downloading', version: v }));
            set(version ? { status: 'ready', version } : { status: 'idle' });
            if (byUser) version ? ask() : dialog.showMessageBox({ type: 'info', message: `You have the newest version (${app.getVersion()}).` });
        } catch (error) {
            log.warn('Update:', error.message);
            set({ status: 'error' });
            if (byUser) dialog.showMessageBox({ type: 'warning', message: 'The update could not be downloaded.', detail: error.message });
        }
    };
    const ask = async () => {
        const { response } = await dialog.showMessageBox({ type: 'question', buttons: ['Later', 'Restart now'], defaultId: 1, cancelId: 0, message: `Version ${state.version} is ready.`, detail: 'It is installed when the program is closed. Unprinted bills stay as they are.' });
        if (response === 1) { restarting = true; installer.restart(); }
    };

    return {
        start() {
            if (!app.isPackaged) return;
            installer = process.platform === 'win32' ? windowsInstaller(log) : process.platform === 'darwin' ? macInstaller(log, dataFolder, () => restarting) : null;
            setTimeout(() => check(), 15000);
            setInterval(() => check(), CHECK_EVERY_MS);
        },
        menuItem() {
            const labels = { checking: 'Looking for a new version...', downloading: `Downloading version ${state.version}...`, ready: `Version ${state.version} is ready: restart now...` };
            return { label: labels[state.status] || 'Look for a new version', enabled: !!installer && !['checking', 'downloading'].includes(state.status), click: () => check(true) };
        },
    };
}

const windowsInstaller = (log) => {
    const { autoUpdater } = require('electron-updater');
    Object.assign(autoUpdater, { autoDownload: false, autoInstallOnAppQuit: true, logger: { info() { }, debug() { }, warn: log.warn, error: log.error } });
    return {
        async fetchNew(onVersion) {
            const result = await autoUpdater.checkForUpdates();
            if (!result?.isUpdateAvailable) return null;
            onVersion(result.updateInfo.version);
            await autoUpdater.downloadUpdate();
            return result.updateInfo.version;
        },
        restart: () => autoUpdater.quitAndInstall(true, true),
    };
};

const isNewer = (a, b) => {
    const [x, y] = [a, b].map(v => v.split('.').map(Number));
    for (let i = 0; i < 3; i++) if (x[i] !== y[i]) return x[i] > y[i];
    return false;
};

/**
 * Electron's own Mac updater needs a paid Apple developer certificate. Without one, this downloads the same zip
 * as on the release page, checks it, and a small script exchanges the app after it has closed.
 */
const macInstaller = (log, dataFolder, isRestart) => {
    const bundle = path.resolve(process.execPath, '..', '..', '..');
    const folder = path.join(dataFolder, 'update');
    const asset = `Sara-Lanka-Desktop-Mac-${process.arch === 'arm64' ? 'Apple-Silicon' : 'Intel'}.zip`;
    let ready = null;

    app.on('will-quit', () => {
        if (!ready) return;
        // $1 process, $2 zip, $3 app, $4 yes = open again. The old app is put back if anything fails.
        const script = `
            while kill -0 "$1" 2>/dev/null; do sleep 0.3; done
            new="$(dirname "$2")/new"; old="$(dirname "$2")/old.app"
            rm -rf "$new" "$old"
            if /usr/bin/ditto -xk "$2" "$new" && /usr/bin/codesign --verify --deep "$new"/*.app; then
                if mv "$3" "$old"; then
                    if /usr/bin/ditto "$new"/*.app "$3"; then echo installed; else echo failed; rm -rf "$3"; mv "$old" "$3"; fi
                fi
            fi
            rm -rf "$new" "$old" "$2"
            if [ "$4" = yes ]; then /usr/bin/open "$3"; fi`;
        const out = fs.openSync(path.join(dataFolder, 'update.log'), 'a');
        spawn('/bin/sh', ['-c', script, 'update', String(process.pid), ready, bundle, isRestart() ? 'yes' : 'no'], { detached: true, stdio: ['ignore', out, out] }).unref();
    });

    return {
        async fetchNew(onVersion) {
            const answer = await net.fetch(`https://api.github.com/repos/${updates.owner}/${updates.repo}/releases/latest`, { headers: { Accept: 'application/vnd.github+json' } });
            if (answer.status === 404) return null; // no release yet
            if (!answer.ok) throw new Error(`GitHub answered ${answer.status}`);
            const release = await answer.json();
            const version = release.tag_name.replace(/^v/, '');
            if (!isNewer(version, app.getVersion())) return null;
            if (bundle.includes('/AppTranslocation/')) throw new Error('Drag the app to the Applications folder first, then open it from there.');
            const file = release.assets.find(a => a.name === asset);
            if (!file?.digest?.startsWith('sha256:')) throw new Error(`${asset} is missing in release ${version}`);
            onVersion(version);
            const download = await net.fetch(file.browser_download_url);
            if (!download.ok) throw new Error(`The download answered ${download.status}`);
            const data = Buffer.from(await download.arrayBuffer());
            if (crypto.createHash('sha256').update(data).digest('hex') !== file.digest.slice(7)) throw new Error('The download is damaged.');
            fs.rmSync(folder, { recursive: true, force: true });
            fs.mkdirSync(folder, { recursive: true });
            ready = path.join(folder, asset);
            fs.writeFileSync(ready, data);
            log.warn(`Version ${version} is downloaded`);
            return version;
        },
        restart: () => app.quit(),
    };
};

module.exports = { createUpdater };
