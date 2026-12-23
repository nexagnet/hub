package vn.nexagnet.hub.notify;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.nexagnet.hub.inbox.CustomerMessaged;

/**
 * Khách nhắn thì báo về điện thoại, ấn vào là mở đúng cuộc trò chuyện. Khách hay gõ nhiều tin ngắn liền nhau nên mỗi cuộc
 * báo cách nhau ít nhất {@link #GAP}; tin tới trong lúc chờ được báo ở lần sau, không bị bỏ. Chỉ giữ trong bộ nhớ.
 */
@Component
public class PhoneAlert {

    private static final Logger log = LoggerFactory.getLogger(PhoneAlert.class);

    static final Duration GAP = Duration.ofMinutes(2);
    /** Nhiều cuộc hơn mức này cùng lúc (ví dụ hub vừa chạy lại) thì gộp một thông báo. */
    static final int SEPARATE = 3;
    static final Duration MAX_RETRY = Duration.ofMinutes(15);
    private static final Map<String, String> PLATFORM = Map.of("zalo", "Zalo", "telegram", "Telegram", "email", "Email");

    private final Ntfy ntfy;
    private final String publicUrl;
    private final boolean enabled;
    private final Clock clock;

    private final Map<Long, CustomerMessaged> waiting = new LinkedHashMap<>();
    /** Chỉ luồng hẹn giờ dùng các trường dưới đây. */
    private final Map<Long, Instant> lastSent = new LinkedHashMap<>();
    private Instant retryAt = Instant.MIN;
    private int failures;

    @Autowired
    public PhoneAlert(Ntfy ntfy, @Value("${hub.notify.public-url:}") String publicUrl) {
        this(ntfy, publicUrl, Clock.systemUTC());
    }

    PhoneAlert(Ntfy ntfy, String publicUrl, Clock clock) {
        this.ntfy = ntfy;
        this.publicUrl = publicUrl.strip().replaceAll("/+$", "");
        this.clock = clock;
        boolean hasUrl = this.publicUrl.startsWith("https://");
        if (ntfy.enabled() && !hasUrl) {
            log.warn("HUB_PUBLIC_URL phải là địa chỉ https:// của hộp thư: tắt báo về điện thoại");
        }
        this.enabled = ntfy.enabled() && hasUrl;
    }

    /** Chạy sau khi tin đã lưu xong. Chỉ ghi nhớ, không gọi mạng, để không làm chậm bộ nối. */
    @TransactionalEventListener
    public void on(CustomerMessaged e) {
        if (enabled) {
            synchronized (waiting) {
                waiting.put(e.conversationId(), e);
            }
        }
    }

    @Scheduled(fixedDelayString = "PT2S")
    void send() {
        Instant now = clock.instant();
        if (!enabled || now.isBefore(retryAt)) {
            return;
        }
        lastSent.values().removeIf(t -> !t.plus(GAP).isAfter(now));
        List<CustomerMessaged> due;
        synchronized (waiting) {
            due = waiting.values().stream().filter(e -> !lastSent.containsKey(e.conversationId())).toList();
        }
        if (due.size() > SEPARATE) {
            deliver(due, "Có tin nhắn mới", due.size() + " cuộc trò chuyện có khách nhắn. Ấn để mở hộp thư.", "/hop-thu?khach=true", now);
            return;
        }
        for (var e : due) {
            if (!deliver(List.of(e), "Có tin nhắn " + PLATFORM.getOrDefault(e.platform(), e.platform()) + " mới", e.account() + ". Ấn để mở cuộc trò chuyện.",
                    "/hop-thu/" + e.conversationId(), now)) {
                return;
            }
        }
    }

    private boolean deliver(List<CustomerMessaged> what, String title, String message, String path, Instant now) {
        // Bỏ khỏi hàng chờ trước khi gửi: tin tới đúng lúc đang gửi sẽ vào lại hàng chờ và được báo lần sau.
        synchronized (waiting) {
            what.forEach(e -> waiting.remove(e.conversationId()));
        }
        if (!ntfy.send(title, message, publicUrl + path)) {
            synchronized (waiting) {
                what.forEach(e -> waiting.putIfAbsent(e.conversationId(), e));
            }
            Duration wait = Duration.ofSeconds(30L << Math.min(failures++, 5));
            retryAt = now.plus(wait.compareTo(MAX_RETRY) > 0 ? MAX_RETRY : wait);
            return false;
        }
        failures = 0;
        what.forEach(e -> lastSent.put(e.conversationId(), now));
        return true;
    }
}
