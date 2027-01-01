// Builds the web app (../my-react-app, which is not changed) into ui/ for the desktop version.
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const web = path.join(root, '..', 'my-react-app');
const ui = path.join(root, 'ui');
const vite = path.join(web, 'node_modules', 'vite', 'bin', 'vite.js');
if (!fs.existsSync(vite)) throw new Error('Run "npm install" in my-react-app first.');

execFileSync(process.execPath, [vite, 'build', '--base=/', `--outDir=${ui}`, '--emptyOutDir'], {
    cwd: web, stdio: 'inherit', env: { ...process.env, VITE_BACKEND_URL: '/backend' }, // answered by src/main.js
});

// Icons and Bootstrap come with the program instead of from the internet
const vendor = path.join(ui, 'assets', 'vendor');
fs.mkdirSync(vendor, { recursive: true });
fs.copyFileSync(path.join(web, 'node_modules', 'bootstrap', 'dist', 'js', 'bootstrap.bundle.min.js'), path.join(vendor, 'bootstrap.bundle.min.js'));
const icons = path.join(root, 'node_modules', 'material-icons', 'iconfont');
for (const file of ['filled.css', 'material-icons.woff2', 'material-icons.woff']) fs.copyFileSync(path.join(icons, file), path.join(vendor, file));

const page = path.join(ui, 'index.html');
let html = fs.readFileSync(page, 'utf8');
const replace = (pattern, text) => {
    if (!pattern.test(html)) throw new Error(`index.html changed: ${pattern} was not found`);
    html = html.replace(pattern, text);
};
replace(/<link href="https:\/\/fonts\.googleapis\.com\/icon[^>]*>/, '<link href="/assets/vendor/filled.css" rel="stylesheet">');
replace(/<script defer src="https:\/\/cdn\.jsdelivr\.net[^>]*><\/script>/, '<script defer src="/assets/vendor/bootstrap.bundle.min.js"></script>');
replace(/<meta charset="UTF-8" \/>/, '<meta charset="UTF-8" />\n    <script src="/desktop/inject.js"></script>');

// The shop programs are only for billing: the website's "Graph" button (today's sales) is left out.
// It is the only on/off button in the top bar; stop here if that changes, so it is noticed.
const layout = fs.readFileSync(path.join(web, 'src', 'components', 'Layout', 'Layout.jsx'), 'utf8');
if (layout.split('aria-pressed').length > 2) throw new Error('Layout.jsx has more than one aria-pressed button: check which one to hide');
replace(/<\/head>/, '    <style>.layout-top-nav button[aria-pressed] { display: none !important; }</style>\n  </head>');
fs.writeFileSync(page, html);
console.log('ui/ is ready');
