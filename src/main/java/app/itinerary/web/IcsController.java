package app.itinerary.web;

import app.itinerary.ics.IcsService;
import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** 行事曆軟體用網址訂閱;不需登入,靠網址裡猜不到的代號當作通行證。 */
@Controller
public class IcsController {

    private final IcsService ics;

    public IcsController(IcsService ics) {
        this.ics = ics;
    }

    @GetMapping("/ics/{token:[A-Za-z0-9_-]+}.ics")
    ResponseEntity<String> feed(@PathVariable String token) {
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", java.nio.charset.StandardCharsets.UTF_8))
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .body(ics.feed(token));
    }
}
