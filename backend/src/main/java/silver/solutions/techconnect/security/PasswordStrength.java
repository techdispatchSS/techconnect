package silver.solutions.techconnect.security;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import silver.solutions.techconnect.exception.ApiException;

/**
 * Refuses passwords an attacker would try first. Length alone lets {@code password1234} through,
 * so this takes away every part that is easy to guess (well-known words, also with the usual
 * a-to-@ swaps, the person's own name and email, years, and runs like 1234, qwerty or aaaa) and
 * asks for a few characters that are left. Nothing is sent anywhere to check it.
 */
public final class PasswordStrength {

    /** 422, so the screens can tell this from a bad link (400) and show the message as it is. */
    private static final HttpStatus STATUS = HttpStatus.UNPROCESSABLE_CONTENT;

    static final String MESSAGE = "That password is too easy to guess. Avoid common words, your "
            + "name and runs like 1234. A few unrelated words together work well.";

    /** Characters that must remain once everything guessable is taken away. */
    private static final int MIN_UNGUESSABLE = 5;
    private static final int MIN_DIFFERENT = 4;
    private static final int MIN_RUN = 3;
    private static final int MIN_PERSONAL = 3;

    private static final List<String> COMMON = List.of(
            "password", "passwort", "passcode", "passphrase", "wagwoord", "letmein", "changeme",
            "welcome", "welkom", "iloveyou", "administrator", "admin", "manager", "controller",
            "technician", "superman", "batman", "spiderman", "pokemon", "starwars", "princess",
            "sunshine", "football", "baseball", "basketball", "soccer", "cricket", "rugby",
            "liverpool", "arsenal", "chelsea", "manchester", "barcelona", "kaizerchiefs",
            "orlandopirates", "springboks", "southafrica", "johannesburg", "capetown", "durban",
            "pretoria", "nigeria", "monkey", "dragon", "shadow", "master", "trustno", "whatever",
            "computer", "internet", "samsung", "google", "facebook", "michael", "jennifer",
            "jordan", "charlie", "secret", "default", "temporary", "company", "hello",
            "login", "access", "test", "user", "guest", "root", "freedom", "blessed", "blessing",
            "jesus", "january", "february", "march", "april", "june", "july", "august",
            "september", "october", "november", "december", "monday", "tuesday", "wednesday",
            "thursday", "friday", "saturday", "sunday", "summer", "winter", "autumn", "spring",
            "techconnect", "techdispatch", "silversolutions", "indomisa");

    private static final List<String> KEYBOARD = List.of(
            "qwertyuiop", "asdfghjkl", "zxcvbnm", "azertyuiop", "qwertzuiop", "1qaz2wsx3edc4rfv",
            "1q2w3e4r5t6y7u8i9o0p", "!@#$%^&*()");

    private PasswordStrength() {}

    /** @param personal the person's name and email, which must not carry the password */
    public static void require(String password, String... personal) {
        if (isGuessable(password, personal)) {
            throw new ApiException(STATUS, MESSAGE);
        }
    }

    static boolean isGuessable(String password, String... personal) {
        String text = repeatedUnit(password.toLowerCase(Locale.ROOT));
        boolean[] guessable = new boolean[text.length()];

        List<String> words = new ArrayList<>(COMMON);
        for (String source : personal) {
            if (source != null) {
                Arrays.stream(source.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                        .filter(part -> part.length() >= MIN_PERSONAL)
                        .forEach(words::add);
            }
        }
        // 1 stands in for both i and l, so the swaps are undone both ways.
        for (String variant : List.of(text, unswap(text, 'i'), unswap(text, 'l'))) {
            words.forEach(word -> mark(variant, word, guessable));
        }
        markKeyboardRuns(text, guessable);
        markSequences(text, guessable);
        markYears(text, guessable);

        StringBuilder left = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (!guessable[i]) {
                left.append(text.charAt(i));
            }
        }
        return left.length() < MIN_UNGUESSABLE || left.chars().distinct().count() < MIN_DIFFERENT;
    }

    /** {@code abxabxabxabx} is only as strong as {@code abx}. */
    private static String repeatedUnit(String text) {
        for (int size = 1; size <= text.length() / 2; size++) {
            if (text.length() % size == 0
                    && text.substring(0, size).repeat(text.length() / size).equals(text)) {
                return text.substring(0, size);
            }
        }
        return text;
    }

    private static String unswap(String text, char one) {
        return text.replace('0', 'o').replace('3', 'e').replace('4', 'a').replace('@', 'a')
                .replace('5', 's').replace('$', 's').replace('7', 't').replace('!', 'i')
                .replace('1', one);
    }

    private static void mark(String text, String word, boolean[] guessable) {
        for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
            Arrays.fill(guessable, at, at + word.length(), true);
        }
    }

    private static void markKeyboardRuns(String text, boolean[] guessable) {
        for (String row : KEYBOARD) {
            String backwards = new StringBuilder(row).reverse().toString();
            for (int i = 0; i + MIN_RUN < text.length(); i++) {
                String four = text.substring(i, i + MIN_RUN + 1);
                if (row.contains(four) || backwards.contains(four)) {
                    Arrays.fill(guessable, i, i + four.length(), true);
                }
            }
        }
    }

    /** aaa, 123, cba: three or more characters a fixed step of 0, 1 or -1 apart. */
    private static void markSequences(String text, boolean[] guessable) {
        for (int i = 0; i + MIN_RUN <= text.length(); i++) {
            int step = text.charAt(i + 1) - text.charAt(i);
            if (Math.abs(step) <= 1 && text.charAt(i + 2) - text.charAt(i + 1) == step) {
                Arrays.fill(guessable, i, i + MIN_RUN, true);
            }
        }
    }

    private static void markYears(String text, boolean[] guessable) {
        for (int i = 0; i + 4 <= text.length(); i++) {
            if (text.substring(i, i + 4).matches("(19|20)\\d\\d")) {
                Arrays.fill(guessable, i, i + 4, true);
            }
        }
    }
}
