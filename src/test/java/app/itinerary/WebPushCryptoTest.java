package app.itinerary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.itinerary.push.WebPushCrypto;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class WebPushCryptoTest {

    // RFC 8291 附錄 A 的測試向量。
    private static final String AS_PRIVATE = "yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw";
    private static final String AS_PUBLIC =
            "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8";
    private static final String UA_PRIVATE = "q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94";
    private static final String UA_PUBLIC =
            "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    private static final String SALT = "DGv6ra1nlYgDCS1FRnbzlw";
    private static final String AUTH_SECRET = "BTBZMqHH6r4Tts7J_aSIgg";
    private static final String PLAINTEXT = "When I grow up, I want to be a watermelon";
    // 標頭(86 位元組)與密文,取自附錄 A,已去掉文件裡的空白與換行。
    // 兩段要各自解碼成位元組再相接:86 不是 3 的倍數,直接把兩段文字黏起來,接縫處的 base64 編碼會不同。
    private static final String EXPECTED_HEADER =
            "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8";
    private static final String EXPECTED_CIPHERTEXT =
            "8pfeW0KbunFT06SuDKoJH9Ql87S1QUrdirN6GcG7sFz1y1sqLgVi1VhjVkHsUoEsbI_0LpXMuGvnzQ";

    private static byte[] b(String base64url) {
        return WebPushCrypto.decodeBase64(base64url);
    }

    /** 呼叫可指定暫時金鑰與鹽值的內部版本(只有測試需要)。 */
    private static byte[] encryptWith(byte[] plaintext, byte[] uaPublic, byte[] auth, KeyPair ephemeral, byte[] salt) throws Exception {
        Method m = WebPushCrypto.class.getDeclaredMethod("encrypt", byte[].class, byte[].class, byte[].class, KeyPair.class, byte[].class);
        m.setAccessible(true);
        return (byte[]) m.invoke(null, plaintext, uaPublic, auth, ephemeral, salt);
    }

    @Test
    void matchesTheOfficialRfc8291TestVector() throws Exception {
        KeyPair ephemeral = new KeyPair(WebPushCrypto.publicKey(b(AS_PUBLIC)), WebPushCrypto.privateKey(b(AS_PRIVATE)));

        byte[] body = encryptWith(PLAINTEXT.getBytes(StandardCharsets.UTF_8), b(UA_PUBLIC), b(AUTH_SECRET), ephemeral, b(SALT));

        byte[] expected = concat(b(EXPECTED_HEADER), b(EXPECTED_CIPHERTEXT));
        assertThat(b(EXPECTED_HEADER)).hasSize(86);
        assertThat(body).isEqualTo(expected);
    }

    /** 以瀏覽器(接收端)的角度解密,確認隨機金鑰與鹽值的版本也能被正確還原。 */
    @Test
    void randomEncryptionCanBeDecryptedByTheReceiver() throws Exception {
        KeyPair receiver = WebPushCrypto.generateKeyPair();
        byte[] uaPublic = WebPushCrypto.encode((ECPublicKey) receiver.getPublic());
        byte[] auth = b(AUTH_SECRET);
        String message = "{\"title\":\"會議 10 分鐘後開始\",\"body\":\"台北\"}";

        byte[] body = WebPushCrypto.encrypt(message.getBytes(StandardCharsets.UTF_8), uaPublic, auth);

        assertThat(decrypt(body, (ECPrivateKey) receiver.getPrivate(), uaPublic, auth)).isEqualTo(message);
        // 每次的鹽值與暫時金鑰都不同,所以同樣內容加密兩次結果不一樣。
        assertThat(WebPushCrypto.encrypt(message.getBytes(StandardCharsets.UTF_8), uaPublic, auth)).isNotEqualTo(body);
    }

    private static String decrypt(byte[] body, ECPrivateKey uaPrivate, byte[] uaPublic, byte[] auth) throws Exception {
        ByteBuffer buffer = ByteBuffer.wrap(body);
        byte[] salt = new byte[16];
        buffer.get(salt);
        int recordSize = buffer.getInt();
        byte[] asPublic = new byte[buffer.get() & 0xff];
        buffer.get(asPublic);
        byte[] ciphertext = new byte[buffer.remaining()];
        buffer.get(ciphertext);
        assertThat(recordSize).isEqualTo(4096);

        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(uaPrivate);
        agreement.doPhase(WebPushCrypto.publicKey(asPublic), true);
        byte[] ecdh = agreement.generateSecret();

        byte[] prkKey = hmac(auth, ecdh);
        byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), uaPublic, asPublic);
        byte[] ikm = Arrays.copyOf(hmac(prkKey, concat(keyInfo, new byte[] {1})), 32);
        byte[] prk = hmac(salt, ikm);
        byte[] cek = Arrays.copyOf(hmac(prk, concat("Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), new byte[] {1})), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, concat("Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), new byte[] {1})), 12);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
        byte[] padded = cipher.doFinal(ciphertext);
        assertThat(padded[padded.length - 1]).isEqualTo((byte) 2); // 最後一個區塊的結尾標記
        return new String(Arrays.copyOf(padded, padded.length - 1), StandardCharsets.UTF_8);
    }

    private static byte[] hmac(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] concat(byte[]... parts) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    @Test
    void tooLongPayloadsAreRejected() {
        byte[] uaPublic = b(UA_PUBLIC);
        byte[] auth = b(AUTH_SECRET);

        assertThat(WebPushCrypto.encrypt(new byte[WebPushCrypto.MAX_PAYLOAD], uaPublic, auth)).isNotEmpty();
        assertThatThrownBy(() -> WebPushCrypto.encrypt(new byte[WebPushCrypto.MAX_PAYLOAD + 1], uaPublic, auth))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void malformedKeysAreRejected() {
        assertThatThrownBy(() -> WebPushCrypto.publicKey(new byte[10])).isInstanceOf(IllegalArgumentException.class);
        byte[] notOnCurve = b(UA_PUBLIC);
        notOnCurve[40] ^= 0x55;
        assertThatThrownBy(() -> WebPushCrypto.publicKey(notOnCurve)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keysSurviveARoundTripThroughTheirRawEncoding() {
        KeyPair pair = WebPushCrypto.generateKeyPair();

        byte[] publicRaw = WebPushCrypto.encode((ECPublicKey) pair.getPublic());
        byte[] privateRaw = WebPushCrypto.encode((ECPrivateKey) pair.getPrivate());

        assertThat(publicRaw).hasSize(65);
        assertThat(privateRaw).hasSize(32);
        assertThat(WebPushCrypto.encode(WebPushCrypto.publicKey(publicRaw))).isEqualTo(publicRaw);
        assertThat(WebPushCrypto.encode(WebPushCrypto.privateKey(privateRaw))).isEqualTo(privateRaw);
    }

    @Test
    void vapidJwtHasTheRightClaimsAndAValidSignature() throws Exception {
        KeyPair pair = WebPushCrypto.generateKeyPair();

        String jwt = WebPushCrypto.vapidJwt("https://fcm.googleapis.com", "mailto:admin@example.com", 1_900_000_000L,
                (ECPrivateKey) pair.getPrivate());

        String[] parts = jwt.split("\\.");
        assertThat(parts).hasSize(3);
        assertThat(new String(b(parts[0]), StandardCharsets.UTF_8)).isEqualTo("{\"typ\":\"JWT\",\"alg\":\"ES256\"}");
        assertThat(new String(b(parts[1]), StandardCharsets.UTF_8))
                .isEqualTo("{\"aud\":\"https://fcm.googleapis.com\",\"exp\":1900000000,\"sub\":\"mailto:admin@example.com\"}");
        byte[] signature = b(parts[2]);
        assertThat(signature).hasSize(64); // r 與 s 各 32 位元組,不是 DER

        Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(pair.getPublic());
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(verifier.verify(signature)).isTrue();
    }

    @Test
    void jsonStringsAreEscaped() {
        assertThat(WebPushCrypto.json("a\"b\\c\nd\u0001")).isEqualTo("\"a\\\"b\\\\c\\nd\\u0001\"");
        assertThat(WebPushCrypto.json(null)).isEqualTo("\"\"");
    }
}
