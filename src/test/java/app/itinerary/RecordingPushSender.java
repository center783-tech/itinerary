package app.itinerary;

import app.itinerary.push.PushSender;
import app.itinerary.push.PushSubscription;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** 測試用的傳送器:不連網路,只記下「要送什麼、送給哪個訂閱」,並且可以指定回傳結果。 */
public class RecordingPushSender implements PushSender {

    public record Sent(String endpoint, String payload) {
    }

    private final List<Sent> sent = new CopyOnWriteArrayList<>();
    private volatile Result nextResult = Result.OK;

    @Override
    public Result send(PushSubscription subscription, String payloadJson) {
        sent.add(new Sent(subscription.getEndpoint(), payloadJson));
        return nextResult;
    }

    public List<Sent> sent() { return sent; }

    public void reset() {
        sent.clear();
        nextResult = Result.OK;
    }

    public void answer(Result result) { this.nextResult = result; }
}