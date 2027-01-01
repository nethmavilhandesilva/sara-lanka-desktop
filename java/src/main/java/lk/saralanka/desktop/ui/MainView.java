package lk.saralanka.desktop.ui;

import com.google.gson.JsonObject;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.print.Printer;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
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
    private final Label date = Ui.label("", "business-date");
    private final Menu printerMenu = new Menu("Printer");
    private Screen screen = () -> { };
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
        setTop(new VBox(buildMenuBar(), buildTopBar()));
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
        show(new LoanView(session, () -> show(new CustomerLoanReport(session, settings))));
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

    /** Puts another screen in the middle. */
    private <T extends Node & Screen> void show(T next) {
        screen.stop();
        screen = next;
        setCenter(next);
        next.start();
    }

    private void showSuppliers() {
        show(new SuppliersView(session, () -> show(new BirthdaysView(session))));
    }

    private void showDayEnd() {
        new DayEndDialog(getScene().getWindow(), session, logOut).show();
    }

    private void showDate(JsonObject setting) {
        date.setText(Json.textOrEmpty(setting, "value"));
    }

    // ------------------------------------------------------------------ menus

    private MenuBar buildMenuBar() {
        MenuItem quit = item("Quit", Platform::exit);
        MenuItem share = item("Two cashiers: connect a second computer...", shareBills);
        share.setDisable(shareBills == null);
        Menu desktop = new Menu("Desktop", null, item("Unprinted lines...", this::showUnprinted), share, item("Change server or main computer...", changeServer),
            new SeparatorMenuItem(), item("Look for a new version...", update), new SeparatorMenuItem(), quit);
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
            choice("Print bills straight away", mode, Settings.PRINT_MODE, BillPrinter.MODE_DIRECT, currentMode),
            choice("Show the print window", mode, Settings.PRINT_MODE, BillPrinter.MODE_DIALOG, currentMode), new SeparatorMenuItem(),
            choice("Default printer of this computer", printer, Settings.PRINTER, "", currentPrinter));
        Printer.getAllPrinters().forEach(p -> printerMenu.getItems().add(choice(p.getName(), printer, Settings.PRINTER, p.getName(), currentPrinter)));
    }

    private void showUnprinted() {
        session.run(() -> new long[] {session.getApi().localCount(), session.getApi().unsentCount()}, counts -> Ui.message(getScene().getWindow(),
            counts[0] + " unprinted bill line(s) in SQLite\nNot in the hosted database yet: " + counts[1] + "\n\n"
                + (shareBills == null ? "Second computer. Main computer: " + settings.get(Settings.MAIN_HOST, "-") : "Server: " + settings.get(Settings.BACKEND_URL, "-")) + "\nData folder: " + settings.getFolder()), problem -> Ui.message(getScene().getWindow(), problem.getMessage()));
    }

    // ------------------------------------------------------------------ bars

    private MenuButton buildMasterMenu() {
        MenuButton menu = new MenuButton(Texts.tr("ප්‍රධාන ගොනුව"), null, item(Texts.tr("පාරිභෝගිකයින්"), () -> show(new CustomersView(session))),
            item(Texts.tr("භාණ්ඩ"), () -> show(new ItemsView(session))), item(Texts.tr("සැපයුම්කරුවන්"), this::showSuppliers),
            item(Texts.tr("කොමිස් මුදල්"), () -> show(new CommissionsView(session, this::showBilling))),
            item(Texts.tr("ප්‍රින්ට් කළ වාර්තා"), () -> show(new PrintedSalesReport(session, settings))), new SeparatorMenuItem(),
            item(Texts.tr("ණය වාර්තාව"), () -> show(new LoanListReport(session, settings))));
        menu.setMinWidth(USE_PREF_SIZE);
        menu.getStyleClass().add("bar-button");
        return menu;
    }

    private static Button greenButton(String text, Runnable action) {
        return Ui.button(Texts.tr(text), action, "bar-button", "green-button");
    }

    /** On a narrow screen the buttons that do not fit go to a second line. */
    private FlowPane buildTopBar() {
        FlowPane bar = new FlowPane(5, 4, Ui.label(Shop.name(), "shop-name"), buildMasterMenu());
        if (session.isAdmin()) {
            bar.getChildren().add(greenButton("මුල් පිටුව", this::showBilling));
        }
        if (!session.isAdmin()) {
            bar.getChildren().addAll(greenButton("මුල් පිටුව", this::showBilling), greenButton("ණය දීම/ගැනීම", this::showLoans),
                greenButton("සැපයුම්කරු බිල්පත්", this::showSupplierBills), greenButton("දින අවසාන ක්‍රියාවලිය", this::showDayEnd),
                paperChoice());
        }
        bar.getChildren().addAll(date, Ui.button(Texts.tr("ආදායම/වියදම"), this::showIncomeExpenses, "bar-button", "yellow-button"),
            Ui.button("SMS", () -> show(new SmsSettingsView(session)), "bar-button"),
            Ui.button(Texts.tr("ඊමේල්"), () -> show(new EmailSettingsView(session)), "bar-button"), languageButton("EN", true), languageButton("සිං", false), Ui.button("Logout", logOut, "bar-button"));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("top-bar");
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
        }, "bar-button", Texts.isEnglish() == english ? "chosen-button" : "other-button");
    }

    private static Button link(String text, Runnable action) {
        return Ui.button(Texts.tr(text), action, "link-button");
    }

    private HBox buildBottomBar() {
        HBox bar = new HBox(30, link("එළවළු", () -> show(new ItemReport(session, settings))), link("බර මත", () -> show(new WeightReport(session, settings))),
            link("වෙනස් කිරීම", () -> show(new AdjustmentReport(session, settings))),
            link("ආදායම් / වියදම්", () -> show(new FinancialReport(session, settings))),
            link("විකුණුම් වාර්තාව", () -> show(new SalesReport(session, settings))), link("සැපයුම් ලාභ", () -> show(new ProfitReport(session, settings))),
            link("සැපයුම් වාර්තාව", () -> show(new SupplierSalesReport(session, settings))),
            link("මිල එකතුව", () -> show(new PriceSummary(session, settings))));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("bottom-bar");
        bar.getChildren().forEach(MainView::keepFocus);
        return bar;
    }
}
