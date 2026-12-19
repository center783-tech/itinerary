package app.itinerary.push;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Web Push 需要的兩件密碼學工作,只用 JDK 內建功能(不依賴第三方函式庫):
 * <ul>
 *   <li>訊息加密,RFC 8291 的 aes128gcm:推播服務(Google、Mozilla、Apple…)只是轉送,內容只有使用者的瀏覽器看得懂;</li>
 *   <li>VAPID 簽章,RFC 8292:用我們的私鑰簽一個 JWT,讓推播服務知道這是同一個伺服器送的。</li>
 * </ul>
 */
public final class WebPushCrypto {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ECParameterSpec P256;

    /** 一筆訊息只用一個加密區塊,大小固定寫在標頭裡。 */
    private static final int RECORD_SIZE = 4096;
    /** 一個區塊扣掉 16 位元組的 GCM 驗證碼與 1 位元組的結尾標記後,最多能放的內容長度。 */
    public static final int MAX_PAYLOAD = RECORD_SIZE - 16 - 1;

    static {
        try {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            P256 = parameters.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private WebPushCrypto() {
    }

    // ------------------------------------------------------------ 加密(RFC 8291)

    /**
     * 用訂閱者的公鑰與驗證密碼加密一則推播內容,傳回可直接當作 HTTP 請求本文的位元組
     * (標頭 + 密文,Content-Encoding: aes128gcm)。
     */
    public static byte[] encrypt(byte[] plaintext, byte[] uaPublic, byte[] authSecret) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return encrypt(plaintext, uaPublic, authSecret, generateKeyPair(), salt);
    }

    /** 可指定暫時金鑰與鹽值的版本,測試時用 RFC 附錄的固定值驗證結果。 */
    static byte[] encrypt(byte[] plaintext, byte[] uaPublic, byte[] authSecret, KeyPair ephemeral, byte[] salt) {
        if (plaintext.length > MAX_PAYLOAD) {
            throw new IllegalArgumentException("推播內容太長(最多 " + MAX_PAYLOAD + " 位元組)");
        }
        try {
            byte[] asPublic = encode((ECPublicKey) ephemeral.getPublic());

            // 1. 雙方各用自己的私鑰與對方的公鑰,算出相同的共享密鑰(ECDH)。
            KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
            agreement.init(ephemeral.getPrivate());
            agreement.doPhase(publicKey(uaPublic), true);
            byte[] ecdhSecret = agreement.generateSecret();

            // 2. 把共享密鑰和訂閱者的驗證密碼混合,得到內容加密用的原料(IKM)。
            //    info 裡放入雙方的公鑰,把密鑰綁定在這一對通訊者身上。
            byte[] prkKey = hmac(authSecret, ecdhSecret);
            byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), uaPublic, asPublic);
            byte[] ikm = hkdfExpand(prkKey, keyInfo, 32);

            // 3. 再用隨機鹽值導出這一則訊息專用的加密金鑰(CEK)與 GCM 的 nonce。
            byte[] prk = hmac(salt, ikm);
            byte[] cek = hkdfExpand(prk, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16);
            byte[] nonce = hkdfExpand(prk, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12);

            // 4. 內容後面補一個 0x02(表示這是最後一個區塊),用 AES-128-GCM 加密。
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
            byte[] ciphertext = cipher.doFinal(concat(plaintext, new byte[] {2}));

            // 5. 標頭:鹽值(16)+ 區塊大小(4)+ 公鑰長度(1)+ 伺服器公鑰(65),後面接密文。
            ByteBuffer body = ByteBuffer.allocate(16 + 4 + 1 + asPublic.length + ciphertext.length);
            body.put(salt).putInt(RECORD_SIZE).put((byte) asPublic.length).put(asPublic).put(ciphertext);
            return body.array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("推播加密失敗", e);
        }
    }

    // ------------------------------------------------------------ VAPID(RFC 8292)

    /**
     * 產生 VAPID 用的 JWT(ES256)。{@code audience} 是推播服務的來源(例如 https://fcm.googleapis.com),
     * 到期時間最多一天;簽章格式是 r 與 s 各 32 位元組直接相接(JWS 規定的格式,不是 DER)。
     */
    public static String vapidJwt(String audience, String subject, long expiresAtEpochSecond, ECPrivateKey key) {
        String header = base64("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        String claims = base64(("{\"aud\":" + jsonString(audience) + ",\"exp\":" + expiresAtEpochSecond
                + ",\"sub\":" + jsonString(subject) + "}").getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + claims;
        try {
            Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
            signature.initSign(key);
            signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + base64(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("VAPID 簽章失敗", e);
        }
    }

    // ------------------------------------------------------------ 金鑰與編碼

    public static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 65 位元組的未壓縮公鑰:0x04 + X(32)+ Y(32),就是瀏覽器推播訂閱裡的 p256dh。 */
    public static ECPublicKey publicKey(byte[] uncompressed) {
        if (uncompressed == null || uncompressed.length != 65 || uncompressed[0] != 4) {
            throw new IllegalArgumentException("公鑰格式不正確");
        }
        ECPoint point = new ECPoint(
                new BigInteger(1, Arrays.copyOfRange(uncompressed, 1, 33)),
                new BigInteger(1, Arrays.copyOfRange(uncompressed, 33, 65)));
        // 公鑰是使用者(訂閱者)送來的資料,JDK 的 KeyFactory 不會替我們檢查點在不在曲線上。
        // 不在曲線上的點會讓 ECDH 洩漏私鑰的資訊(invalid curve attack),所以一定要自己驗證。
        if (!isOnCurve(point)) {
            throw new IllegalArgumentException("公鑰不在曲線上");
        }
        try {
            return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, P256));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("公鑰格式不正確", e);
        }
    }

    /** 座標在有限體內,而且滿足曲線方程式 y² = x³ + ax + b (mod p)。 */
    private static boolean isOnCurve(ECPoint point) {
        BigInteger p = ((ECFieldFp) P256.getCurve().getField()).getP();
        BigInteger x = point.getAffineX();
        BigInteger y = point.getAffineY();
        if (x.signum() < 0 || x.compareTo(p) >= 0 || y.signum() < 0 || y.compareTo(p) >= 0) {
            return false;
        }
        BigInteger left = y.multiply(y).mod(p);
        BigInteger right = x.pow(3).add(P256.getCurve().getA().multiply(x)).add(P256.getCurve().getB()).mod(p);
        return left.equals(right);
    }

    public static ECPrivateKey privateKey(byte[] raw) {
        try {
            return (ECPrivateKey) KeyFactory.getInstance("EC")
                    .generatePrivate(new ECPrivateKeySpec(new BigInteger(1, raw), P256));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("私鑰格式不正確", e);
        }
    }

    public static byte[] encode(ECPublicKey key) {
        byte[] out = new byte[65];
        out[0] = 4;
        System.arraycopy(fixed(key.getW().getAffineX(), 32), 0, out, 1, 32);
        System.arraycopy(fixed(key.getW().getAffineY(), 32), 0, out, 33, 32);
        return out;
    }

    public static byte[] encode(ECPrivateKey key) {
        return fixed(key.getS(), 32);
    }

    /** base64url,不補 =(推播相關的規格都這樣寫)。 */
    public static String base64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static byte[] decodeBase64(String text) {
        return Base64.getUrlDecoder().decode(text);
    }

    // ------------------------------------------------------------ 內部工具

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    /** HKDF-Expand 取不超過 32 位元組時只需要一輪:HMAC(prk, info || 0x01) 的前幾個位元組。 */
    private static byte[] hkdfExpand(byte[] prk, byte[] info, int length) throws GeneralSecurityException {
        return Arrays.copyOf(hmac(prk, concat(info, new byte[] {1})), length);
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] part : parts) {
            total += part.length;
        }
        byte[] out = new byte[total];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    /** 轉成固定長度的無號大端位元組(BigInteger 的 toByteArray 可能多一個符號位元組或少補零)。 */
    private static byte[] fixed(BigInteger value, int length) {
        byte[] raw = value.toByteArray();
        if (raw.length == length) {
            return raw;
        }
        byte[] out = new byte[length];
        if (raw.length > length) {
            System.arraycopy(raw, raw.length - length, out, 0, length); // 去掉前面的符號位元組 0x00
        } else {
            System.arraycopy(raw, 0, out, length - raw.length, raw.length);
        }
        return out;
    }

    private static String jsonString(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.append('"').toString();
    }

    /** 給呼叫端組推播內容 JSON 時用的跳脫。 */
    public static String json(String text) {
        return jsonString(text == null ? "" : text);
    }
}
