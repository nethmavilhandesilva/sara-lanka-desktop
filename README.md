# Sara Lanka Desktop

Windows and Mac version of the billing system. It shows the same screens as `../my-react-app` (built from that
folder, which is not changed) and uses the same hosted Laravel API. No backend change is needed.

Installer: `release/Sara-Lanka-Desktop-Setup.exe` (Windows 10 and 11, 64-bit and 32-bit, one file for both).

Mac apps (macOS 12 or newer): `release/Sara-Lanka-Desktop-Mac-Apple-Silicon.zip` (M1 and newer) and
`release/Sara-Lanka-Desktop-Mac-Intel.zip`. Open the zip and drag the app to Applications. It is not signed with an
Apple developer account, so the first time: try to open it, then System Settings > Privacy & Security > Open Anyway.
On Mac keyboards press fn together with F1, F2, F4, F5 and F10.

## New versions

Every push to the web app's repository (`BanuRi2002-GIT/Sara-Lanka-frontend`, branch `main`) or to this one makes a
new version: `.github/workflows/release.yml` builds the three files, starts them on a Windows and a Mac computer,
and publishes them under Releases only when that works. A change in the web app is noticed within about 15 to 30 minutes.

Installed programs look for a new version when they start and every 2 hours, download it in the background and install
it when the program is closed. Menu Desktop > Look for a new version does it at once. Unprinted bills are not touched.

Newest files: https://github.com/nethmavilhandesilva/sara-lanka-desktop/releases/latest

## Two cashiers

One computer is the main computer: it keeps the SQLite file. On it: menu Desktop > Two cashiers, switch on the
connection. On the second computer choose "Second computer" on the first screen and type the code shown there.

- Both see held (F5) and printed bills. A bill that is still being typed is only on its own screen.
- As on the website, a login with the role "User" sees only its own bills: to share the lists, both use the same login.
- The main computer must be on, with the program open, and both must be on the same network (port 47815).
- The connection is encrypted with the code. Keep the code private.

## Where a bill is stored

| Action | SQLite (this computer) | Hosted database (MySQL) |
| --- | --- | --- |
| Lines of the bill being typed | yes | no |
| F5 (move to unprinted) | stays | also saved |
| Edit or delete in an unprinted bill | changed | also changed |
| F1 (print customer bill) | the bill's lines are deleted | the lines get the bill number |
| F4 (print supplier bill) | lines of unprinted customer bills stay | the lines get the supplier bill number |
| Supplier bill screen | lines from both, each line once | |
| Reports, loans, income and expenses | never | always |

Opening an unprinted bill reads it from SQLite. Changes wait in order and are sent when the internet is back. If a held
bill is edited, printed or deleted on the website, the copy here follows (a deleted one is kept 60 days in the table `removed`).

A line is deleted from SQLite only after the server confirms it. If the connection drops while printing,
the line stays here and is sent again with the same key, which the server saves only once.

## Good to know

- Printing needs internet (the server gives the bill number). Entering, editing and F5 work without it.
- Lines of a bill that is still being typed are only on the computer (with two cashiers: on the main computer). The
  website, the hosted reports and day process do not have them. Day process warns when there are any.
- Day process moves held bills to the history with the day, as the website does.
- As on the website, editing a saved bill sends the admin SMS of the backend.
- The hosted record is created with F5 or at print time, so its created time and its weight breakdown start then.
- If the answer to a print was lost, the lines are locked for about a minute until the program knows whether
  the server saved them. If it did, the bill appears in the printed list.
- Data folder: menu Desktop > Open data folder. It holds the SQLite file (one per server), the settings, a log
  and one backup a day (last 7). Uninstalling keeps it.
- Menu Printer: print straight away (default) or with the Windows print window, and which printer.

## Build the exe again (after changing the web app)

Node.js 22 or newer, on Windows, or on Linux/Mac with Wine:

    cd my-react-app  && npm install
    cd ../desktop-app && npm install && npm run exe

Mac apps: `npm run mac` on a Mac. (On Linux it needs `zip` and `rcodesign`.)

`npm start` runs it without building (after `npm run ui`). `npm test` needs a test copy of the backend, see
`test/localApi.test.js`; never point it at the live server.

## Files

- `src/localApi.js`: the rules in the table above
- `src/localDb.js`: the SQLite tables
- `src/main.js`: window, menu, printing, server choice
- `src/link.js`, `src/share.html`: two computers, one SQLite file
- `src/updater.js`: new versions from GitHub
- `src/smoke.js`: the check GitHub runs before publishing
- `src/inject.js`: sends bill printing to the chosen printer
- `scripts/build-ui.mjs`: builds the web app for the desktop
- `scripts/build-mac.mjs`: makes the Mac apps

`GRAM_DEDUCTION_SUPPLIERS` in `src/localApi.js` is a copy of the list in the backend's `SupplierController.php`:
change both together.
