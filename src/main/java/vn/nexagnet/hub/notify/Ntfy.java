package vn.nexagnet.hub.notify;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gửi một thông báo tới kênh ntfy (HUB_NTFY_URL). Ai biết tên kênh đều đọc được, nên tên kênh không bao giờ vào log
 * và người gọi không được đưa nội dung tin hay thông tin khách vào đây.
 */
@Component
public class Ntfy {

    private static final Logger log = LoggerFactory.getLogger(Ntfy.class);

    private final JsonMapper json;
    private URI server;
    private String topic;
    private HttpClient client;

    public Ntfy(JsonMapper json, @Value("${hub.notify.ntfy-url:}") String url) {
        this.json = json;
        if (url.isBlank()) {
            return;
        }
        URI u = parse(url.strip());
        if (u == null) {
            // Sai cấu hình thì chỉ tắt phần báo, hộp thư vẫn phải chạy.
            log.warn("HUB_NTFY_URL sai (cần https://máy-chủ/tên-kênh, tên kênh 16 đến 64 ký tự chữ, số, - hoặc _): tắt báo về điện thoại");
            return;
        }
        server = u.resolve("/");
        topic = u.getPath().substring(1);
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    private static URI parse(String url) {
        try {
            URI u = URI.create(url);
            boolean safe = "https".equals(u.getScheme()) || "http".equals(u.getScheme()) && "127.0.0.1".equals(u.getHost());
            return safe && u.getHost() != null && u.getRawUserInfo() == null && u.getRawQuery() == null && u.getRawFragment() == null
                    && u.getRawPath().matches("/[A-Za-z0-9_-]{16,64}") ? u : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    boolean enabled() {
        return client != null;
    }

    /** {@code click} là địa chỉ mở ra khi ấn vào thông báo. Trả false nếu chưa chắc đã gửi được. */
    boolean send(String title, String message, String click) {
        try {
            var body = json.writeValueAsBytes(Map.of("topic", topic, "title", title, "message", message, "click", click));
            var req = HttpRequest.newBuilder(server).timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            int code = client.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (code / 100 != 2) {
                log.warn("ntfy trả mã {}, sẽ thử lại", code);
            }
            return code / 100 == 2;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("Không gửi được tới ntfy ({}), sẽ thử lại", e.getClass().getSimpleName());
            return false;
        }
    }
}
