# Sara Lanka Desktop (Java)

The billing program for Windows 7 and later (32 and 64 bit) and for Mac. Java 11, JavaFX, no other user interface technology.

Bills being typed and held bills (F5) are kept in SQLite on the computer. Held bills are also saved in the hosted MySQL
database; printed bills are only there. The program reaches MySQL through the same Laravel API as the website.

## Source

| Package | What it does |
|---|---|
| `lk.saralanka.desktop` | Start, settings, login session, texts |
| `lk.saralanka.desktop.data` | SQLite, the connection to the server, and the rules for saving, holding and printing |
| `lk.saralanka.desktop.ui` | The screens and the bill layouts |

`LocalApi` is the entry point of the data package: every screen sends its requests there.

## Build

1. Install **Azul Zulu JDK FX 11** (contains JavaFX) and Maven, and set `JAVA_HOME` to that JDK.
2. `mvn package` compiles and runs the tests.
3. `java -jar target/app/sara-lanka-desktop.jar` starts the program.

Installers are made with `packaging/package.sh`, on the system they are for. `jpackage` came after Java 11, so that command
is taken from a JDK 17 (`JPACKAGE_JDK`); the program itself is packed with a Java 11 runtime, which Windows 7 needs.
On GitHub, a push to the branch `java` makes a release `v2.0.<number>` in two steps. First the small update, which is only the
program's own jar: after one or two minutes the installed programs can have it. Then all installers are built, installed and checked
(`--self-check`) on Windows and Mac, and added to the release; if that fails, the release is withdrawn.

The installed programs look for a new release on Mondays (or on the next day they are used) and use it when they are opened the next
time; "Look for a new version" in the Program menu does it at once. `Launcher` starts the newest small update, and the version before
if it does not start. When `pom.xml`, `packaging/`, `Launcher`, `NewerProgram` or `SmallUpdates` change, raise `base` in
`version.properties`: then the whole program is downloaded and installed.

## Two cashiers

The main computer keeps SQLite and answers the second one (`LinkServer`, `RemoteApi`, port 47816). Messages are encrypted with a
key made from the pairing code.

## Design

The look (`style.css`, `BrandPane`, `SideMenu`) follows the website: the same colours, bars, side menu and login page. The colours have
names at the top of `style.css`, so a colour is changed at one place. Printed bills do not use these colours.

The pictures `icon-*.png` were made from Noto Color Emoji (SIL Open Font License 1.1) and Material Icons (Apache License 2.0).

`NotoSansSinhala-Bold.ttf` (SIL Open Font License 1.1) is used for the screens on a Mac, because the Sinhala font of macOS has no bold letters.
Printed papers keep the font of the computer.
