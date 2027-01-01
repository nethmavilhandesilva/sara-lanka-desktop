package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.print.Printer;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Settings;
import lk.saralanka.desktop.Shop;
import lk.saralanka.desktop.Texts;
import lk.saralanka.desktop.data.Json;

/** The window after the login: menus and buttons above and below, the chosen screen in the middle. */
public class MainView extends BorderPane {

    private final Session session;
    private final Settings settings;
    private final Runnable logOut;
    private final Runnable reopen;
    private final Runnable changeServer;
    private final Runnable shareBills;
    private final Runnable update;
    private static final String OPEN = "open-screen";
    // The pages of the master file
    private static final String CUSTOMERS = "පාරිභෝගිකයින්";
    private static final String ITEMS = "භාණ්ඩ";
    private static final String SUPPLIERS = "සැපයුම්කරුවන්";
    private static final String COMMISSIONS = "කොමිස් මුදල්";
    private static final String LOAN_REPORT = "ණය වාර්තාව";
    private static final double ICON_SIZE = 15;
    private static final String GREEN = "green-button";

    private final Label date = Ui.label("", "system-date");
    private final Menu printerMenu = new Menu(Texts.tr("මුද්‍රකය"));
    private Screen screen = () -> { };
    /** The button that leads to the screen in the middle; it is highlighted. */
    private Labeled openButton;
    private Button home;
    private MenuButton masterMenu;
    private BillingView billing;

    /**
     * @param logOut       shows the login page
     * @param reopen       builds this view again, for example in another language
     * @param changeServer shows the set-up page
     * @param shareBills   shows the page for a second computer; null when this is the second computer
     * @param update       looks for a new version, or installs the one that is ready
     */
    public MainView(Session session, Settings settings, Runnable logOut, Runnable reopen, Runnable changeServer, Runnable shareBills, Runnable update) {
        this.session = session;
        this.settings = settings;
        this.logOut = logOut;
        this.reopen = reopen;
        this.changeServer = changeServer;
        this.shareBills = shareBills;
        this.update = update;
        setTop(new VBox(buildInfoRow(), buildTopBar()));
        setBottom(buildBottomBar());
    }

    /** Shows the billing screen. */
    public void start() {
        showBilling();
        session.run(() -> session.request("GET", "/settings", null).getObject(), this::showDate, problem -> date.setText(""));
    }

    public void close() {
        screen.stop();
    }

    /** The billing screen is kept, so a line that is being typed is still there after a look at another screen. */
    private void showBilling() {
        highlight(home);
        if (session.isAdmin()) {
            show(new AdminView(session, settings));
        } else {
            if (billing == null) {
                billing = new BillingView(session, settings);
            }
            show(billing);
        }
    }

    private void showLoans() {
        showBeside(null, new LoanView(session, () -> show(new CustomerLoanReport(session, settings))));
    }

    private void showSupplierBills() {
        show(new SupplierView(session, settings, this::showSupplierLoans));
    }

    private void showSupplierLoans() {
        show(new SupplierLoansView(session, settings, () -> show(new FarmerReport(session, settings)), () -> show(new SupplierPaymentsReport(session, settings))));
    }

    private void showIncomeExpenses() {
        show(new IncomeExpenseView(session, () -> show(new LoanDetailReport(session, settings))));
    }

    private void highlight(Labeled button) {
        if (openButton != null) {
            openButton.getStyleClass().remove(OPEN);
        }
        openButton = button;
        openButton.getStyleClass().add(OPEN);
    }

    /** Puts another screen in the middle. */
    private <T extends Node & Screen> void show(T next) {
        show(next, next);
    }

    /** @param page the screen, or what it stands in */
    private void show(Screen next, Node page) {
        screen.stop();
        screen = next;
        setCenter(page);
        next.start();
    }

    /**
     * Puts another screen in the middle, with the black side menu at its left.
     *
     * @param button the text of the button of the side menu that leads to the screen, or null
     */
    private <T extends Node & Screen> void showBeside(String button, T next) {
        SideMenu menu = new SideMenu(button);
        menu.addButton("shop", "මුල් පිටුව", this::showBilling);
        menu.addTitle("ප්‍රධාන දත්ත");
        menu.addButton("people", CUSTOMERS, this::showCustomers);
        menu.addButton("items", ITEMS, this::showItems);
        menu.addButton("lorry", SUPPLIERS, this::showSuppliers);
        menu.addButton("commission", COMMISSIONS, this::showCommissions);
        menu.addLine();
        menu.addButton("bank", LOAN_REPORT, this::showLoanReport, "yellow-text");
        show(next, new BorderPane(next, null, null, null, menu));
    }

    private void showCustomers() {
        highlight(masterMenu);
        showBeside(CUSTOMERS, new CustomersView(session));
    }

    private void showItems() {
        highlight(masterMenu);
        showBeside(ITEMS, new ItemsView(session));
    }

    private void showCommissions() {
        highlight(masterMenu);
        showBeside(COMMISSIONS, new CommissionsView(session, this::showBilling));
    }

    private void showLoanReport() {
        highlight(masterMenu);
        showBeside(LOAN_REPORT, new LoanListReport(session, settings));
    }

    private void showSuppliers() {
        highlight(masterMenu);
        showBeside(SUPPLIERS, new SuppliersView(session, () -> showBeside(SUPPLIERS, new BirthdaysView(session))));
    }

    private void showDayEnd() {
        new DayEndDialog(Ui.windowOf(this), session, logOut).show();
    }

    private void showDate(JsonObject setting) {
        date.setText(Texts.tr("පද්ධති දිනය") + ": " + Json.textOrEmpty(setting, "value"));
    }

    // ------------------------------------------------------------------ menus

    /** The menus, and beside them the date, who is logged in and the language. On a Mac the menus are at the top of the screen. */
    private HBox buildInfoRow() {
        HBox row = new HBox(buildMenuBar(), Ui.spacer(), date, Ui.label(session.getUserName(), "strong-text"), languageButton("EN", true), languageButton("සිං", false),
            Ui.button(Texts.tr("ඉවත් වන්න"), logOut, "language-button"));
        row.getStyleClass().add("info-row");
        row.getChildren().forEach(MainView::keepFocus);
        return row;
    }

    private MenuBar buildMenuBar() {
        MenuItem quit = item(Texts.tr("වැඩසටහන වසන්න"), Platform::exit);
        MenuItem share = item(Texts.tr("අයකැමියන් දෙදෙනෙක්: දෙවන පරිගණකය සම්බන්ධ කරන්න..."), shareBills);
        share.setDisable(shareBills == null);
        Menu desktop = new Menu(Texts.tr("වැඩසටහන"), null, item(Texts.tr("මුද්‍රණය නොකළ පේළි..."), this::showUnprinted), share, item(Texts.tr("සේවාදායකය හෝ ප්‍රධාන පරිගණකය වෙනස් කරන්න..."), changeServer),
            new SeparatorMenuItem(), item(Texts.tr("නව අනුවාදයක් සොයන්න..."), update), new SeparatorMenuItem(), quit);
        printerMenu.setOnShowing(event -> fillPrinterMenu());
        fillPrinterMenu();
        MenuBar bar = new MenuBar(desktop, printerMenu);
        bar.setUseSystemMenuBar(true);
        return bar;
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> action.run());
        return item;
    }

    private RadioMenuItem choice(String text, ToggleGroup group, String setting, String value, String current) {
        RadioMenuItem item = new RadioMenuItem(text);
        item.setMnemonicParsing(false); // "_" belongs to the name of the printer
        item.setToggleGroup(group);
        item.setSelected(value.equals(current));
        item.setOnAction(event -> settings.set(setting, value));
        return item;
    }

    private void fillPrinterMenu() {
        ToggleGroup mode = new ToggleGroup();
        ToggleGroup printer = new ToggleGroup();
        String currentMode = settings.get(Settings.PRINT_MODE, BillPrinter.MODE_DIRECT);
        String currentPrinter = settings.get(Settings.PRINTER, "");
        printerMenu.getItems().setAll(
            choice(Texts.tr("බිල්පත් වහාම මුද්‍රණය කරන්න"), mode, Settings.PRINT_MODE, BillPrinter.MODE_DIRECT, currentMode),
            choice(Texts.tr("මුද්‍රණ කවුළුව පෙන්වන්න"), mode, Settings.PRINT_MODE, BillPrinter.MODE_DIALOG, currentMode), new SeparatorMenuItem(),
            choice(Texts.tr("මෙම පරිගණකයේ පෙරනිමි මුද්‍රකය"), printer, Settings.PRINTER, "", currentPrinter));
        Printer.getAllPrinters().forEach(p -> printerMenu.getItems().add(choice(p.getName(), printer, Settings.PRINTER, p.getName(), currentPrinter)));
    }

    private void showUnprinted() {
        session.run(() -> new long[] {session.getApi().localCount(), session.getApi().unsentCount()}, counts -> Ui.message(Ui.windowOf(this),
            Texts.tr("මුද්‍රණය නොකළ පේළි") + ": " + counts[0] + "\n" + Texts.tr("තවම සේවාදායකයට නොයැවූ පේළි") + ": " + counts[1] + "\n\n"
                + (shareBills == null ? Texts.tr("ප්‍රධාන පරිගණකය") + ": " + settings.get(Settings.MAIN_HOST, "-")
                    : Texts.tr("සේවාදායකය") + ": " + settings.get(Settings.BACKEND_URL, "-"))
                + "\n" + Texts.tr("දත්ත ෆෝල්ඩරය") + ": " + settings.getFolder()), problem -> Ui.message(Ui.windowOf(this), problem.getMessage()));
    }

    // ------------------------------------------------------------------ bars

    private MenuButton buildMasterMenu() {
        masterMenu = new MenuButton(Texts.tr("ප්‍රධාන ගොනුව"), Icons.get("menu", ICON_SIZE));
        masterMenu.getItems().addAll(item(Texts.tr(CUSTOMERS), this::showCustomers), item(Texts.tr(ITEMS), this::showItems),
            item(Texts.tr(SUPPLIERS), this::showSuppliers), item(Texts.tr(COMMISSIONS), this::showCommissions),
            item(Texts.tr("ප්‍රින්ට් කළ වාර්තා"), () -> {
                highlight(masterMenu);
                show(new PrintedSalesReport(session, settings));
            }), new SeparatorMenuItem(), item(Texts.tr(LOAN_REPORT), this::showLoanReport));
        masterMenu.setMinWidth(USE_PREF_SIZE);
        masterMenu.getStyleClass().add("bar-button");
        return masterMenu;
    }

    /** A button of the bars that opens a screen. */
    private Button screenButton(String text, Runnable open, String... styleClasses) {
        Button button = Ui.button(Texts.tr(text), () -> { }, "bar-button");
        button.getStyleClass().addAll(styleClasses);
        button.setOnAction(event -> {
            highlight(button);
            open.run();
        });
        return button;
    }

    private static Button withIcon(Button button, String icon) {
        button.setGraphic(Icons.get(icon, ICON_SIZE));
        return button;
    }

    /** On a narrow screen the buttons that do not fit go to a second line. */
    private FlowPane buildTopBar() {
        Label shop = Ui.label(Shop.name(), "shop-name");
        shop.setGraphic(Icons.get("shop", 18));
        home = screenButton("මුල් පිටුව", this::showBilling);
        FlowPane bar = new FlowPane(5, 5, shop, buildMasterMenu(), home);
        if (!session.isAdmin()) {
            bar.getChildren().addAll(screenButton("ණය දීම/ගැනීම", this::showLoans, GREEN), screenButton("සැපයුම්කරු බිල්පත්", this::showSupplierBills, GREEN),
                Ui.button(Texts.tr("දින අවසාන ක්‍රියාවලිය"), this::showDayEnd, "bar-button", GREEN), paperChoice());
        }
        bar.getChildren().addAll(withIcon(screenButton("ආදායම/වියදම", this::showIncomeExpenses, "yellow-button"), "money"),
            withIcon(screenButton("SMS", () -> show(new SmsSettingsView(session))), "mobile"),
            withIcon(screenButton("ඊමේල්", () -> show(new EmailSettingsView(session))), "mail"));
        return finish(bar, "top-bar");
    }

    private static FlowPane finish(FlowPane bar, String styleClass) {
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add(styleClass);
        bar.getChildren().forEach(MainView::keepFocus);
        return bar;
    }

    /** The cursor stays in the entry fields; these buttons are for the mouse. */
    private static void keepFocus(Node node) {
        node.setFocusTraversable(false);
    }

    private ComboBox<String> paperChoice() {
        ComboBox<String> paper = new ComboBox<>();
        paper.getItems().addAll("Thermal", "A4 Paper");
        paper.getSelectionModel().select(BillPrinter.PAPER_A4.equals(settings.get(Settings.PAPER, BillPrinter.PAPER_THERMAL)) ? 1 : 0);
        paper.setMinWidth(USE_PREF_SIZE);
        paper.setOnAction(event -> settings.set(Settings.PAPER,
            paper.getSelectionModel().getSelectedIndex() == 1 ? BillPrinter.PAPER_A4 : BillPrinter.PAPER_THERMAL));
        return paper;
    }

    private Button languageButton(String text, boolean english) {
        return Ui.button(text, () -> {
            if (Texts.isEnglish() != english) {
                settings.set(Settings.LANGUAGE, english ? "en" : "si");
                Texts.setEnglish(english);
                reopen.run();
            }
        }, "language-button", Texts.isEnglish() == english ? "chosen-button" : "other-button");
    }

    private FlowPane buildBottomBar() {
        FlowPane bar = new FlowPane(4, 4, Ui.label(Texts.tr("වාර්තා") + ":"), screenButton("එළවළු", () -> show(new ItemReport(session, settings))),
            screenButton("බර මත", () -> show(new WeightReport(session, settings))), screenButton("වෙනස් කිරීම", () -> show(new AdjustmentReport(session, settings))),
            screenButton("ආදායම් / වියදම්", () -> show(new FinancialReport(session, settings))),
            screenButton("විකුණුම් වාර්තාව", () -> show(new SalesReport(session, settings))),
            screenButton("සැපයුම් ලාභ", () -> show(new ProfitReport(session, settings))),
            screenButton("සැපයුම් වාර්තාව", () -> show(new SupplierSalesReport(session, settings))),
            screenButton("මිල එකතුව", () -> show(new PriceSummary(session, settings))));
        return finish(bar, "bottom-bar");
    }
}
