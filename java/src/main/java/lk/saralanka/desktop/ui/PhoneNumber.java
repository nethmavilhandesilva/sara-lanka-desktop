package lk.saralanka.desktop.ui;

/** Checks phone numbers for SMS. */
final class PhoneNumber {

    private PhoneNumber() {
    }

    /** Returns the number as 07xxxxxxxx, or an empty text when it is not a mobile number. */
    static String mobile(String value) {
        String digits = value == null ? "" : value.replaceAll("\\D", "");
        if (digits.length() == 11 && digits.startsWith("94")) {
            digits = "0" + digits.substring(2);
        } else if (digits.length() == 9 && digits.startsWith("7")) {
            digits = "0" + digits;
        }
        return digits.matches("07\\d{8}") ? digits : "";
    }
}
