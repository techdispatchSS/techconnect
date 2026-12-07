package silver.solutions.techconnect.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PhoneLinksTest {

    @Test
    void writesNumbersInFullInternationalForm() {
        assertThat(PhoneLinks.whatsapp("082 000 0000")).isEqualTo("27820000000");
        assertThat(PhoneLinks.whatsapp("+27 (82) 000-0000")).isEqualTo("27820000000");
        assertThat(PhoneLinks.whatsapp("0027 82 000 0000")).isEqualTo("27820000000");
        assertThat(PhoneLinks.whatsapp("+254 712 345 678")).isEqualTo("254712345678");
    }

    @Test
    void givesNothingForSomethingThatIsNotANumber() {
        assertThat(PhoneLinks.whatsapp(null)).isNull();
        assertThat(PhoneLinks.whatsapp("ask at reception")).isNull();
        assertThat(PhoneLinks.whatsapp("1234")).isNull();
    }
}
