package silver.solutions.techconnect.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordStrengthTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "password1234", "P@ssw0rd2024", "Passw0rd!Passw0rd!", "qwertyuiop12", "123456789012",
        "aaaaaaaaaaaa", "abcabcabcabc", "xyqxyqxyqxyq", "Welcome12345", "iloveyou2024", "Summer2026!!",
        "TechConnect1!", "techconnect2026", "1q2w3e4r5t6y", "adminadmin123", "Liverpool2024!",
        "987654321098", "Admin@123456", "letmein12345", "ThandiMokoena1", "thandi.m0k0ena"
    })
    void refusesWhatAnAttackerWouldTryFirst(String password) {
        assertThatThrownBy(() -> PasswordStrength.require(password, "Thandi Mokoena", "thandi.m@example.test"))
                .hasMessage(PasswordStrength.MESSAGE);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "correct horse battery staple", "kettle-orbit-violin", "xK9#mQ2$vL7!", "brand-new-password-0",
        "boerewors op die braai", "7Tq!zR4wLpe8", "Ngiyabonga kakhulu 88", "wachtwoord-olifant-tafel"
    })
    void acceptsUnrelatedWordsAndRandomCharacters(String password) {
        assertThat(PasswordStrength.isGuessable(password, "Thandi Mokoena", "thandi.m@example.test")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"kettle-orbit-violin"})
    void copesWithAMissingOrShortName(String password) {
        assertThat(PasswordStrength.isGuessable(password, null, "", "Al", "e@t.za")).isFalse();
    }
}
