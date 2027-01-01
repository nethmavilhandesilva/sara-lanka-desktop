package lk.saralanka.desktop.ui;

import javafx.scene.control.Button;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.data.DataLock;
import lk.saralanka.desktop.data.LinkCipher;
import lk.saralanka.desktop.data.ServerClient;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/** The first page on a new computer: which server the shop uses. */
public class SetupView extends FormPage {

    private static final Map<String, String> SERVERS = new LinkedHashMap<>();
    private static final Set<String> THIS_COMPUTER = Set.of("localhost", "127.0.0.1");

    static {
        SERVERS.put("upload.lk (Sara Lanka)", "https://upload.lk/Sara-Lanka-Backend");
        SERVERS.put("goviraju.lk (Shantha)", "https://goviraju.lk/shantha_backend/public");
    }

    /** Connects this computer to the main one. */
    public interface Joining {

        /** Returns what went wrong, or null. Takes some seconds; not for the JavaFX thread. */
        String join(String pairingCode, String address);
    }

    private final Consumer<String> whenChosen;
    private final Joining joining;
    private final Runnable whenJoined;
    private final ToggleGroup choice = new ToggleGroup();
    private final RadioButton other = new RadioButton("Another address");
    private final TextField address = new TextField();
    private final RadioButton second = new RadioButton("Second cashier: use the bills of the main computer");
    private final TextField code = new TextField();
    private final TextField host = new TextField();
    private final Button button = Ui.button("Save and continue", this::save, "primary-button");

    /**
     * @param current    the address in use, or an empty text
     * @param whenChosen gets the address of the server when this is the main computer
     * @param whenJoined called when this is the second computer and the main one was found
     */
    public SetupView(String current, Consumer<String> whenChosen, Joining joining, Runnable whenJoined) {
        super("මෙම පරිගණකය සකසන්න / Set up this computer", "Choose the server your shop's website uses. Printed bills are saved in its database.");
        this.whenChosen = whenChosen;
        this.joining = joining;
        this.whenJoined = whenJoined;
        add(Ui.label("Main computer, or the only one", "form-label"));
        SERVERS.forEach((name, url) -> {
            RadioButton server = new RadioButton(name + "\n" + url);
            server.setUserData(url);
            server.setToggleGroup(choice);
            server.setSelected(url.equals(current));
            add(server);
        });
        other.setToggleGroup(choice);
        address.setPromptText("https://...");
        address.focusedProperty().addListener((property, before, focused) -> other.setSelected(focused || other.isSelected()));
        if (!current.isEmpty() && choice.getSelectedToggle() == null) {
            other.setSelected(true);
            address.setText(current);
        }
        second.setToggleGroup(choice);
        code.setPromptText("Code, for example ABCD-EFGH-JKMN");
        host.setPromptText("Address of the main computer (only if it is not found)");
        code.focusedProperty().addListener((property, before, focused) -> second.setSelected(focused || second.isSelected()));
        add(other, address, Ui.label("Second computer", "form-label"), second, code, host);
        addErrorBox();
        button.setDefaultButton(true);
        add(button);
    }

    private void save() {
        if (choice.getSelectedToggle() == null) {
            showError("Please choose one.");
            return;
        }
        if (second.isSelected()) {
            join();
            return;
        }
        String url = (other.isSelected() ? address.getText() : (String) choice.getSelectedToggle().getUserData()).trim().replaceAll("/+$", "").replaceAll("/api$", "");
        String problem = problemOf(url);
        if (problem != null) {
            showError(problem);
            return;
        }
        showError(null);
        button.setDisable(true);
        Session checker = new Session(null);
        // Asking for a protected list without a login: the right server answers 401
        checker.run(() -> new ServerClient(url, new DataLock()).send("GET", "/settings", null, null, ServerClient.READ_TIMEOUT).getStatus(), status -> {
            button.setDisable(false);
            if (status == 401) {
                whenChosen.accept(url);
            } else {
                showError("This address answers, but it is not the billing backend (status " + status + ").");
            }
        }, error -> {
            button.setDisable(false);
            showError("No answer from this address. " + error.getMessage());
        });
    }

    private void join() {
        if (!LinkCipher.isComplete(code.getText())) {
            showError("The code has 12 letters and numbers. It is shown on the main computer.");
            return;
        }
        showError(null);
        button.setDisable(true);
        button.setText("Looking for the main computer...");
        new Session(null).run(() -> Optional.ofNullable(joining.join(code.getText(), host.getText().trim())), problem -> {
            button.setDisable(false);
            button.setText("Save and continue");
            if (problem.isPresent()) {
                showError(problem.get());
            } else {
                whenJoined.run();
            }
        }, error -> {
            button.setDisable(false);
            showError(error.getMessage());
        });
    }

    private static String problemOf(String url) {
        try {
            URI parsed = new URI(url);
            if (parsed.getHost() == null) {
                return "Please enter a full address, for example https://example.com/backend";
            }
            boolean safe = "https".equals(parsed.getScheme()) || THIS_COMPUTER.contains(parsed.getHost());
            return safe ? null : "The address must start with https://";
        } catch (URISyntaxException e) {
            return "Please enter a full address, for example https://example.com/backend";
        }
    }
}
