package lk.saralanka.desktop.data;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Locale;

/**
 * Encrypts what two computers of the shop send each other (AES-256-GCM). The key is made from the pairing code, so a
 * computer without the code can neither read nor change nor send anything.
 */
public final class LinkCipher {

    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 12;
    private static final int GROUP = 4;
    private static final int ROUNDS = 200_000;
    private static final int KEY_BITS = 256;
    private static final int TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    private static final byte[] SALT = "sara-lanka-desktop".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    public LinkCipher(String pairingCode) {
        try {
            PBEKeySpec spec = new PBEKeySpec(clean(pairingCode).toCharArray(), SALT, ROUNDS, KEY_BITS);
            key = new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(), "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e); // every Java has these methods
        }
    }

    /** A new pairing code, for example "ABCD-EFGH-JKMN". */
    public static String newCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(i > 0 && i % GROUP == 0 ? "-" : "").append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
        }
        return code.toString();
    }

    private static String clean(String code) {
        return code.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    public static boolean isComplete(String code) {
        return clean(code).length() == CODE_LENGTH;
    }

    /** @param purpose the other side must name the same purpose to read the message */
    public byte[] encrypt(byte[] message, String purpose) {
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(iv);
        byte[] encrypted = run(Cipher.ENCRYPT_MODE, iv, message, 0, message.length, purpose);
        byte[] result = Arrays.copyOf(iv, iv.length + encrypted.length);
        System.arraycopy(encrypted, 0, result, iv.length, encrypted.length);
        return result;
    }

    /** Throws WrongCodeException when the message was not written with the same code and purpose. */
    public byte[] decrypt(byte[] message, String purpose) {
        if (message.length < IV_BYTES) {
            throw new WrongCodeException();
        }
        return run(Cipher.DECRYPT_MODE, Arrays.copyOf(message, IV_BYTES), message, IV_BYTES, message.length - IV_BYTES, purpose);
    }

    private byte[] run(int mode, byte[] iv, byte[] data, int start, int length, String purpose) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(purpose.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(data, start, length);
        } catch (GeneralSecurityException e) {
            if (mode == Cipher.DECRYPT_MODE) {
                throw new WrongCodeException();
            }
            throw new IllegalStateException(e);
        }
    }

    /** The message cannot be read: the computers have different codes. */
    public static class WrongCodeException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        WrongCodeException() {
            super("The pairing code is wrong.");
        }
    }
}
