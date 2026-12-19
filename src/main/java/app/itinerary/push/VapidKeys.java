package app.itinerary.push;

import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 伺服器的推播身分(VAPID 金鑰對)。第一次需要時才產生,存在資料庫裡,之後重啟、重新部署都沿用:
 * 金鑰一旦換掉,所有使用者既有的推播訂閱都會失效,得重新開啟提醒。
 */
@Component
public class VapidKeys {

    private static final String PUBLIC_NAME = "vapid.public";
    private static final String PRIVATE_NAME = "vapid.private";

    private final AppSettingRepository settings;
    private final TransactionTemplate transaction;

    private volatile ECPrivateKey privateKey;
    private volatile String publicKeyText;

    public VapidKeys(AppSettingRepository settings, TransactionTemplate transaction) {
        this.settings = settings;
        this.transaction = transaction;
    }

    /** 瀏覽器訂閱時要帶的 applicationServerKey(65 位元組公鑰的 base64url)。 */
    public String publicKey() {
        load();
        return publicKeyText;
    }

    public ECPrivateKey privateKey() {
        load();
        return privateKey;
    }

    /** 第一次呼叫時讀取或產生,之後直接用記憶體裡的。同時進來的多個請求只會產生一次。 */
    private synchronized void load() {
        if (privateKey != null) {
            return;
        }
        transaction.executeWithoutResult(status -> {
            var storedPublic = settings.findById(PUBLIC_NAME);
            var storedPrivate = settings.findById(PRIVATE_NAME);
            if (storedPublic.isPresent() && storedPrivate.isPresent()) {
                publicKeyText = storedPublic.get().getValue();
                privateKey = WebPushCrypto.privateKey(WebPushCrypto.decodeBase64(storedPrivate.get().getValue()));
                return;
            }
            KeyPair pair = WebPushCrypto.generateKeyPair();
            publicKeyText = WebPushCrypto.base64(WebPushCrypto.encode((ECPublicKey) pair.getPublic()));
            privateKey = (ECPrivateKey) pair.getPrivate();
            settings.save(new AppSetting(PUBLIC_NAME, publicKeyText));
            settings.save(new AppSetting(PRIVATE_NAME, WebPushCrypto.base64(WebPushCrypto.encode(privateKey))));
        });
    }
}
