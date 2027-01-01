// Makes the Mac apps (Apple Silicon and Intel) from src/ and ui/. Run "npm run ui" first, or use "npm run mac".
import { packager } from '@electron/packager';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const { productName, version, devDependencies } = JSON.parse(fs.readFileSync(path.join(root, 'package.json'), 'utf8'));
const release = path.join(root, 'release');
const work = path.join(release, 'mac');
const NAMES = { arm64: 'Apple-Silicon', x64: 'Intel' };
const included = ['/src', '/ui', '/build', '/build/icon.png', '/package.json'];

for (const arch of Object.keys(NAMES)) {
    const [folder] = await packager({
        dir: root, out: work, overwrite: true, platform: 'darwin', arch, asar: true, prune: false,
        name: productName, appVersion: version, electronVersion: devDependencies.electron,
        appBundleId: 'lk.saralanka.desktop', appCategoryType: 'public.app-category.business', icon: path.join(root, 'build', 'icon.icns'),
        extendInfo: { NSLocalNetworkUsageDescription: 'Connects the two cashier computers of the shop.' },
        ignore: (file) => file !== '' && !included.some(p => file === p || ((p === '/src' || p === '/ui') && file.startsWith(`${p}/`))),
    });
    const app = path.join(folder, `${productName}.app`);
    // Apple Silicon starts only signed programs. This is a signature without an Apple developer account.
    if (process.platform === 'darwin') execFileSync('codesign', ['--force', '--deep', '--sign', '-', app], { stdio: 'inherit' });
    else execFileSync(process.env.RCODESIGN || 'rcodesign', ['sign', app], { stdio: 'inherit' });

    const zip = path.join(release, `Sara-Lanka-Desktop-Mac-${NAMES[arch]}.zip`);
    fs.rmSync(zip, { force: true });
    execFileSync('zip', ['-qry', zip, `${productName}.app`], { cwd: folder }); // -y keeps the links inside the app
    console.log('Ready:', zip);
}
fs.rmSync(work, { recursive: true, force: true });
