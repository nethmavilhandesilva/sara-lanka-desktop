package lk.saralanka.desktop.ui;

import javafx.scene.control.Button;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import lk.saralanka.desktop.Session;
import lk.saralanka.desktop.Texts;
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
    private final RadioButton other = new RadioButton(Texts.tr("වෙනත් ලිපිනයක්"));
    private final TextField address = new TextField();
    private final RadioButton second = new RadioButton(Texts.tr("දෙවන අයකැමි: ප්‍රධාන පරිගණකයේ බිල්පත් භාවිතා කරන්න"));
    private final TextField code = new TextField();
    private final TextField host = new TextField();
    private final Button button = Ui.button(Texts.tr("සුරකින්න"), this::save, "primary-button");

    /**
     * @param current    the address in use, or an empty text
     * @param whenChosen gets the address of the server when this is the main computer
     * @param whenJoined called when this is the second computer and the main one was found
     */
    public SetupView(String current, Consumer<String> whenChosen, Joining joining, Runnable whenJoined) {
        super(Texts.tr("මෙම පරිගණකය සකසන්න"), Texts.tr("ඔබේ වෙළඳසැලේ වෙබ් අඩවිය භාවිතා කරන සේවාදායකය තෝරන්න. මුද්‍රණය කළ බිල්පත් එහි සුරැකේ."));
        this.whenChosen = whenChosen;
        this.joining = joining;
        this.whenJoined = whenJoined;
        add(Ui.label(Texts.tr("ප්‍රධාන හෝ එකම පරිගණකය"), "form-label"));
        SERVERS.forEach((name, url) -> {
            RadioButton server = new RadioButton(name + "\n" + url);
            server.setMnemonicParsing(false); // "_" belongs to the address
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
        code.setPromptText(Texts.tr("කේතය, උදා:") + " ABCD-EFGH-JKMN");
        host.setPromptText(Texts.tr("ප්‍රධාන පරිගණකයේ ලිපිනය (හමු නොවුණොත් පමණක්)"));
        code.focusedProperty().addListener((property, before, focused) -> second.setSelected(focused || second.isSelected()));
        add(other, address, Ui.label(Texts.tr("දෙවන පරිගණකය"), "form-label"), second, code, host);
        addErrorBox();
        button.setDefaultButton(true);
        add(button);
    }

    private void save() {
        if (choice.getSelectedToggle() == null) {
            showError(Texts.tr("කරුණාකර එකක් තෝරන්න."));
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
                showError(Texts.tr("මෙම ලිපිනය බිල්පත් පද්ධතියේ සේවාදායකය නොවේ.") + " (" + status + ")");
            }
        }, error -> {
            button.setDisable(false);
            showError(Texts.tr("මෙම ලිපිනයෙන් පිළිතුරක් නැත.") + " " + error.getMessage());
        });
    }

    private void join() {
        if (!LinkCipher.isComplete(code.getText())) {
            showError("The code has 12 letters and numbers. It is shown on the main computer.");
            return;
        }
        showError(null);
        button.setDisable(true);
        button.setText(Texts.tr("ප්‍රධාන පරිගණකය සොයමින්..."));
        new Session(null).run(() -> Optional.ofNullable(joining.join(code.getText(), host.getText().trim())), problem -> {
            button.setDisable(false);
            button.setText(Texts.tr("සුරකින්න"));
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
                return Texts.tr("සම්පූර්ණ ලිපිනය ඇතුළත් කරන්න, උදා:") + " https://example.com/backend";
            }
            boolean safe = "https".equals(parsed.getScheme()) || THIS_COMPUTER.contains(parsed.getHost());
            return safe ? null : Texts.tr("ලිපිනය ආරම්භ විය යුත්තේ:") + " https://";
        } catch (URISyntaxException e) {
            return Texts.tr("සම්පූර්ණ ලිපිනය ඇතුළත් කරන්න, උදා:") + " https://example.com/backend";
        }
    }
}
