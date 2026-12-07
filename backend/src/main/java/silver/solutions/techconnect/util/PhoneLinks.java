package silver.solutions.techconnect.util;

/**
 * A phone number as WhatsApp wants it in a {@code wa.me} link: the full international number,
 * digits only. Numbers written the local way (a leading 0) are read as South African, where the
 * business operates.
 */
public final class PhoneLinks {

    private static final String HOME_DIAL_CODE = "27";

    private PhoneLinks() {
    }

    /** Null when there is no number, or too few digits to be one. */
    public static String whatsapp(String phone) {
        if (phone == null) {
            return null;
        }
        String raw = phone.trim();
        String digits = raw.replaceAll("[^0-9]", "");
        String international;
        if (raw.startsWith("+")) {
            international = digits;
        } else if (digits.startsWith("00")) {
            international = digits.substring(2);
        } else if (digits.startsWith("0")) {
            international = HOME_DIAL_CODE + digits.substring(1);
        } else {
            international = digits;
        }
        return international.length() < 9 || international.length() > 15 ? null : international;
    }
}
