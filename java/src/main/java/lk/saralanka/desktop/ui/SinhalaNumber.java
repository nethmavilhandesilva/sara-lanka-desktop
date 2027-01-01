package lk.saralanka.desktop.ui;

/** Writes an amount in Sinhala words, for the spoken bill total. */
final class SinhalaNumber {

    private static final String[] ONES = {"", "එක", "දෙක", "තුන", "හතර", "පහ", "හය", "හත", "අට", "නවය"};
    private static final String[] TEENS = {"දහය", "එකොළහ", "දොළහ", "දහතුන", "දාහතර", "පහළොව්", "දහසය", "දාහත", "දහඅට", "දහනවය"};
    private static final String[] TENS_BEFORE_ONES = {"", "", "විසි", "තිස්", "හතළිස්", "පණස්", "හැට", "හැත්තෑ", "අසූ", "අනූ"};
    private static final String[] TENS = {"", "", "විස්ස", "තිහ", "හතළිහ", "පනහ", "හැට", "හැත්තෑව", "අසූව", "අනූව"};
    private static final String[] HUNDREDS = {"", "එකසිය", "දෙසිය", "තුන්සිය", "හාරසිය", "පන්සිය", "හයසිය", "හත්සිය", "අටසිය", "නවසිය"};
    private static final int CRORE = 10_000_000;
    private static final int LAKH = 100_000;
    private static final int THOUSAND = 1000;

    private SinhalaNumber() {
    }

    static String words(double amount) {
        long number = Math.round(Math.abs(amount));
        if (number == 0) {
            return "බිංදුව";
        }
        String words = group(number / CRORE, "කෝටි") + group(number % CRORE / LAKH, "ලක්ෂ") + group(number % LAKH / THOUSAND, "දහස්")
            + threeDigits((int) (number % THOUSAND));
        return words.trim();
    }

    private static String group(long number, String name) {
        return number == 0 ? "" : threeDigits((int) number) + " " + name + " ";
    }

    private static String threeDigits(int number) {
        return (HUNDREDS[number / 100] + " " + twoDigits(number % 100)).trim();
    }

    private static String twoDigits(int number) {
        if (number < 10) {
            return ONES[number];
        }
        if (number < 20) {
            return TEENS[number - 10];
        }
        return number % 10 == 0 ? TENS[number / 10] : TENS_BEFORE_ONES[number / 10] + ONES[number % 10];
    }
}
