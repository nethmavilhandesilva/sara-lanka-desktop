package lk.saralanka.desktop;

import java.util.List;

/** The shop details on the bills and screens. */
public final class Shop {

    public static final String PHONE = "0662284697";
    public static final String BILL_BADGE = "R22";
    public static final String BILL_ADDRESS = "එළවළු විකුණුම් කරුවෝ, වි. ආර්ථික මධ්‍යස්ථානය මීගොඩ";
    public static final String BILL_PHONES = "0773591631,0112184768,0727298300";
    public static final List<String> BILL_FOOTER = List.of(
        "විකිණූ පසු භාණ්ඩ නැවත භාර ගනු නොලැබේ",
        "පරිගණක ක්‍රමවේදය සකසා ඇති ආයතනය: 0714806727");

    private Shop() {
    }

    public static String name() {
        return Texts.tr("නිව්සර ලංකා");
    }
}
