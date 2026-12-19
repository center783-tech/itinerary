package app.itinerary.push;

/** 把一則推播送到一個訂閱。獨立成介面,測試時可以換成不會真的連網路的版本。 */
public interface PushSender {

    enum Result {
        /** 推播服務收下了。 */
        OK,
        /** 這個訂閱已經失效(使用者關掉通知、解除安裝或換了瀏覽器),應該刪掉。 */
        GONE,
        /** 暫時失敗(網路或服務問題),訂閱先留著。 */
        FAILED
    }

    Result send(PushSubscription subscription, String payloadJson);
}
