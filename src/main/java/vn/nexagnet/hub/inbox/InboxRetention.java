package vn.nexagnet.hub.inbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Xóa nội dung tin quá hạn (mặc định 90 ngày, cùng hạn với sổ tin của adh). Đặt HUB_KEEP_DAYS=0 thì không xóa gì.
 * CHỈ xóa tin và sổ sự kiện; không bao giờ xóa danh tính khách, cuộc trò chuyện hay tài khoản.
 */
@Component
public class InboxRetention {

    private static final Logger log = LoggerFactory.getLogger(InboxRetention.class);
    static final int BATCH = 1000;
    static final int MIN_DAYS = 30;

    private final JdbcClient jdbc;
    private final int keepDays;

    public InboxRetention(JdbcClient jdbc, @Value("${hub.keep-days:90}") int keepDays) {
        if (keepDays != 0 && keepDays < MIN_DAYS) {
            throw new IllegalArgumentException("HUB_KEEP_DAYS phải là 0 (không xóa) hoặc từ " + MIN_DAYS + " ngày");
        }
        this.jdbc = jdbc;
        this.keepDays = keepDays;
    }

    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT24H")
    void daily() {
        int n = purge();
        if (n > 0) {
            log.info("Đã xóa {} tin quá {} ngày", n, keepDays);
        }
    }

    /** Xóa từng lô nhỏ để không giữ khóa lâu; trả số tin đã xóa. */
    int purge() {
        if (keepDays == 0) {
            return 0;
        }
        int messages = purge("message", "sent_at");
        purge("event", "created_at");
        return messages;
    }

    private int purge(String table, String column) {
        int total = 0;
        int n;
        do {
            n = jdbc.sql("DELETE FROM " + table + " WHERE id IN (SELECT id FROM " + table + " WHERE " + column
                            + " < now() - make_interval(days => :days) ORDER BY id LIMIT " + BATCH + ")")
                    .param("days", keepDays)
                    .update();
            total += n;
        } while (n == BATCH);
        return total;
    }
}
