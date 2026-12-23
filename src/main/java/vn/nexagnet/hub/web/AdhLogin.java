package vn.nexagnet.hub.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Đăng nhập bằng tài khoản adh. Hub không bao giờ thấy mật khẩu adh: trình duyệt sang adh, adh trả về một vé ngắn hạn
 * "hạn.chữ ký" (HMAC-SHA256 bằng khóa chung HUB_LOGIN_SECRET) gắn với đúng địa chỉ hub và đúng trình duyệt đã xin.
 * Trình duyệt giữ một mã ngẫu nhiên trong cookie, trên đường dẫn chỉ có bản băm, nên lộ đường dẫn cũng không dùng được vé.
 * Phía adh: vn.shop.crm.security.HubLogin, hai bên phải ghép chuỗi ký giống hệt nhau.
 */
@Component
public class AdhLogin {

    static final String COOKIE = "hub_xin_vao";
    /** Đủ lâu để gõ mật khẩu adh, kể cả khi vừa bị adh khóa 15 phút. */
    static final Duration COOKIE_TTL = Duration.ofMinutes(20);
    /** Vé adh cấp chỉ sống 60 giây; vé ghi hạn xa hơn mức này là vé lạ. */
    static final long MAX_TICKET_SECONDS = 120;
    static final int MIN_SECRET = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final String secret;
    private final List<URI> adhUrls;
    private final Clock clock;

    @Autowired
    public AdhLogin(@Value("${hub.adh.login-secret:}") String secret, @Value("${hub.adh.urls:}") String urls) {
        this(secret, urls, Clock.systemUTC());
    }

    AdhLogin(String secret, String urls, Clock clock) {
        this.secret = secret.trim();
        this.adhUrls = Arrays.stream(urls.split(",")).map(String::trim).filter(s -> !s.isEmpty()).map(URI::create).toList();
        this.clock = clock;
    }

    /** Địa chỉ adh cùng tên miền với địa chỉ hub đang mở (hub.x.vn đi với adh.x.vn); trống là không dùng được cách này. */
    Optional<URI> adhFor(HttpServletRequest req) {
        if (secret.length() < MIN_SECRET) {
            return Optional.empty();
        }
        String parent = parent(req.getServerName());
        return parent.isEmpty() ? Optional.empty() : adhUrls.stream().filter(u -> parent.equals(parent(u.getHost()))).findFirst();
    }

    /** Dùng lại mã đang có để mở nhiều tab cùng lúc không làm hỏng nhau. */
    String nonce(String current) {
        if (current != null && current.matches("[0-9a-f]{64}")) {
            return current;
        }
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    URI askUrl(URI adh, HttpServletRequest req, String nonce) {
        return URI.create(adh.getScheme() + "://" + adh.getRawAuthority() + "/dang-nhap-hop-thu?hub=" + origin(req) + "&ma=" + hash(nonce));
    }

    boolean valid(String ticket, String nonce, HttpServletRequest req) {
        if (ticket == null || nonce == null || adhFor(req).isEmpty() || !ticket.matches("[0-9]{1,12}\\.[0-9a-f]{64}")) {
            return false;
        }
        int dot = ticket.indexOf('.');
        String expires = ticket.substring(0, dot);
        byte[] want = sign(secret, origin(req), expires, hash(nonce)).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(want, ticket.substring(dot + 1).getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        long left = Long.parseLong(expires) - clock.instant().getEpochSecond();
        return left > 0 && left <= MAX_TICKET_SECONDS;
    }

    static String sign(String secret, String hubOrigin, String expires, String challenge) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("hop-thu-v1\n" + hubOrigin + "\n" + expires + "\n" + challenge).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không tạo được chữ ký", e);
        }
    }

    static String hash(String nonce) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(nonce.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không băm được", e);
        }
    }

    static String origin(HttpServletRequest req) {
        int port = req.getServerPort();
        boolean usual = port == ("https".equals(req.getScheme()) ? 443 : 80);
        return req.getScheme() + "://" + req.getServerName() + (usual ? "" : ":" + port);
    }

    private static String parent(String host) {
        int dot = host == null ? -1 : host.indexOf('.');
        return dot < 0 ? "" : host.substring(dot + 1).toLowerCase();
    }
}
