package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.security.Totp;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** TOTP 計算:RFC 6238 附錄的官方測試向量(SHA-1,密鑰 ASCII "12345678901234567890")。 */
class TotpTest {

    private static final String SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

    private static long step(long epochSecond) {
        return Totp.stepAt(Instant.ofEpochSecond(epochSecond));
    }

    @Test
    void matchesTheRfc6238TestVectors() {
        assertThat(Totp.code(SECRET, step(59), 8)).isEqualTo("94287082");
        assertThat(Totp.code(SECRET, step(1111111109L), 8)).isEqualTo("07081804");
        assertThat(Totp.code(SECRET, step(1111111111L), 8)).isEqualTo("14050471");
        assertThat(Totp.code(SECRET, step(1234567890L), 8)).isEqualTo("89005924");
        assertThat(Totp.code(SECRET, step(2000000000L), 8)).isEqualTo("69279037");
        assertThat(Totp.code(SECRET, step(20000000000L), 8)).isEqualTo("65353130");
    }

    @Test
    void base32RoundTrips() {
        assertThat(Totp.decode(SECRET)).isEqualTo("12345678901234567890".getBytes(StandardCharsets.US_ASCII));
        assertThat(Totp.encode(Totp.decode(SECRET))).isEqualTo(SECRET);
        String fresh = Totp.newSecret();
        assertThat(fresh).hasSize(32).matches("[A-Z2-7]+");
        assertThat(Totp.encode(Totp.decode(fresh))).isEqualTo(fresh);
        assertThatThrownBy(() -> Totp.decode("not base32!")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsOneStepOfClockDriftButNotMore() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        long current = Totp.stepAt(now);
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, current), now, -1)).isEqualTo(current);
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, current - 1), now, -1)).isEqualTo(current - 1);
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, current + 1), now, -1)).isEqualTo(current + 1);
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, current + 2), now, -1)).isEqualTo(-1);
        assertThat(Totp.matchingStep(SECRET, Totp.code(SECRET, current - 2), now, -1)).isEqualTo(-1);
    }

    @Test
    void aCodeCannotBeUsedTwice() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        long current = Totp.stepAt(now);
        String code = Totp.code(SECRET, current);
        assertThat(Totp.matchingStep(SECRET, code, now, current - 1)).isEqualTo(current);
        assertThat(Totp.matchingStep(SECRET, code, now, current)).isEqualTo(-1);
    }

    @Test
    void rejectsMalformedInput() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        assertThat(Totp.matchingStep(SECRET, null, now, -1)).isEqualTo(-1);
        assertThat(Totp.matchingStep(SECRET, "12345", now, -1)).isEqualTo(-1);
        assertThat(Totp.matchingStep(SECRET, "abcdef", now, -1)).isEqualTo(-1);
        // 輸入時中間有空白(例如 "123 456")要能接受
        String code = Totp.code(SECRET, Totp.stepAt(now));
        assertThat(Totp.matchingStep(SECRET, code.substring(0, 3) + " " + code.substring(3), now, -1))
                .isEqualTo(Totp.stepAt(now));
    }

    @Test
    void otpauthUriCarriesTheSecretAndEscapesTheLabel() {
        String uri = Totp.uri("Itinerary", "a b@example.com", SECRET);
        assertThat(uri).startsWith("otpauth://totp/Itinerary:a%20b%40example.com?secret=" + SECRET)
                .contains("issuer=Itinerary").contains("digits=6").contains("period=30");
    }
}
