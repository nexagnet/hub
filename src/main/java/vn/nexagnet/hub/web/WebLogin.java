package vn.nexagnet.hub.web;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Đăng nhập giao diện bằng mã quản trị (HUB_ADMIN_TOKEN). Phiên là cookie tự ký "hạn.chữ ký", không lưu ở máy chủ:
 * đổi mã quản trị là mọi phiên cũ hết hiệu lực. Mã phải từ {@value #MIN_TOKEN} ký tự, ngắn hơn thì giao diện tắt.
 */
@Component
public class WebLogin {

    static final String COOKIE = "hub_phien";
    static final Duration TTL = Duration.ofDays(30);
    static final int MIN_TOKEN = 24;

    static final int MAX_FAILURES = 5;
    static final Duration LOCK = Duration.ofMinutes(15);
    private static final int MAX_TRACKED = 1000;

    /** Số lần sai gần đây theo địa chỉ mạng; chỉ trong bộ nhớ, có trần để không ai làm đầy RAM. */
    private record Failures(int count, Instant last) {
    }

    private final Map<String, Failures> failures = new LinkedHashMap<>();

    private final String token;
    private final Clock clock;

    @Autowired
    public WebLogin(@Value("${hub.admin.token:}") String token) {
        this(token, Clock.systemUTC());
    }

    WebLogin(String token, Clock clock) {
        this.token = token;
        this.clock = clock;
    }

    boolean enabled() {
        return token.length() >= MIN_TOKEN;
    }

    boolean correct(String given) {
        return enabled() && given != null && same(token, given.trim());
    }

    /** Đã sai {@value #MAX_FAILURES} lần và chưa qua thời gian khóa kể từ lần sai cuối. */
    synchronized boolean blocked(String address) {
        Failures f = failures.get(address);
        return f != null && f.count >= MAX_FAILURES && f.last.plus(LOCK).isAfter(clock.instant());
    }

    synchronized void failed(String address) {
        Instant now = clock.instant();
        Failures f = failures.remove(address);
        int before = f != null && f.last.plus(LOCK).isAfter(now) ? f.count : 0;
        if (failures.size() >= MAX_TRACKED) {
            failures.remove(failures.keySet().iterator().next());
        }
        failures.put(address, new Failures(before + 1, now));
    }

    String newSession() {
        String expires = String.valueOf(clock.instant().plus(TTL).getEpochSecond());
        return expires + "." + sign(expires);
    }

    boolean valid(String session) {
        if (!enabled() || session == null) {
            return false;
        }
        int dot = session.indexOf('.');
        if (dot < 1 || !same(sign(session.substring(0, dot)), session.substring(dot + 1))) {
            return false;
        }
        // Chữ ký đúng thì phần hạn chắc chắn là số do chính hub ghi.
        return Long.parseLong(session.substring(0, dot)) > clock.instant().getEpochSecond();
    }

    private String sign(String expires) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("phien-web." + expires).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không tạo được chữ ký", e);
        }
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
