package lk.saralanka.desktop.ui;

import javafx.scene.Node;
import javafx.scene.control.PasswordField;
import lk.saralanka.desktop.Texts;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** A field for the password that opens reports of earlier days and the credit limit of a new customer. */
class ManagerPassword extends PasswordField {

    /** SHA-256 of the password. */
    private static final String HASH = "9e6ee4d41a5779147b4715c057456bb7a108ffeda5e952c26abf2d93a0fa7b6d";

    /** @param locked disabled until the password is right */
    ManagerPassword(Node... locked) {
        setPromptText(Texts.tr("පස්වර්ඩ්"));
        setLocked(locked, true);
        textProperty().addListener((property, before, text) -> setLocked(locked, !HASH.equals(sha256(text))));
    }

    private static void setLocked(Node[] nodes, boolean isLocked) {
        for (Node node : nodes) {
            node.setDisable(isLocked);
        }
    }

    private static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return String.format("%064x", new BigInteger(1, hash));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java has SHA-256
        }
    }
}
