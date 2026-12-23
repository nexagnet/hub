package vn.nexagnet.hub.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;
import vn.nexagnet.hub.inbox.InboxQueries;

/**
 * Giao diện xem hộp thư: HTML dựng ở máy chủ, ưu tiên điện thoại, không script. CHỈ XEM, không có nút gửi.
 * Mọi chữ lấy từ cơ sở dữ liệu đều qua esc vì nội dung tin là của người ngoài viết.
 */
@RestController
public class InboxPages {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VN);
    private static final Map<String, String> PLATFORM = Map.of("zalo", "Zalo", "telegram", "Telegram", "email", "Email");
    private static final int MAX_PAGE = 1000;

    private final InboxQueries inbox;
    private final WebLogin login;

    public InboxPages(InboxQueries inbox, WebLogin login) {
        this.inbox = inbox;
        this.login = login;
    }

    @GetMapping("/")
    public ResponseEntity<String> home() {
        return redirect("/hop-thu", null);
    }

    @GetMapping("/dang-nhap")
    public ResponseEntity<String> loginPage() {
        if (!login.enabled()) {
            return html(503, "Chưa bật", "<main><h1>Hộp thư chưa bật</h1><p>Máy chủ chưa đặt mã quản trị (HUB_ADMIN_TOKEN, từ "
                    + WebLogin.MIN_TOKEN + " ký tự).</p></main>");
        }
        return html(200, "Đăng nhập", loginForm(""));
    }

    @PostMapping("/dang-nhap")
    public ResponseEntity<String> login(@RequestParam(name = "ma", required = false) String token, HttpServletRequest req) {
        if (!login.correct(token)) {
            return html(401, "Đăng nhập", loginForm("<p class=\"loi\" role=\"alert\">Mã quản trị không đúng.</p>"));
        }
        return redirect("/hop-thu", cookie(login.newSession(), WebLogin.TTL, req));
    }

    @PostMapping("/dang-xuat")
    public ResponseEntity<String> logout(HttpServletRequest req) {
        return redirect("/dang-nhap", cookie("", Duration.ZERO, req));
    }

    @GetMapping("/hop-thu")
    public ResponseEntity<String> conversations(
            @CookieValue(name = WebLogin.COOKIE, required = false) String session,
            @RequestParam(name = "tk", required = false) Long account,
            @RequestParam(name = "trang", defaultValue = "1") int page) {
        if (!login.valid(session)) {
            return redirect("/dang-nhap", null);
        }
        int p = Math.max(1, Math.min(page, MAX_PAGE));
        var accounts = inbox.accounts();
        var rows = inbox.conversations(account, p);
        var b = new StringBuilder("<header><h1>Hộp thư</h1><form method=\"post\" action=\"/dang-xuat\"><button>Đăng xuất</button></form></header>");
        if (accounts.size() > 1) {
            b.append("<nav aria-label=\"Tài khoản\">").append(tab("/hop-thu", "Tất cả", account == null));
            for (var a : accounts) {
                b.append(tab("/hop-thu?tk=" + a.id(), a.name(), account != null && account == a.id()));
            }
            b.append("</nav>");
        }
        b.append("<main>");
        if (rows.items().isEmpty()) {
            b.append("<p class=\"trong\">").append(accounts.isEmpty() ? "Chưa khai báo tài khoản nào." : "Chưa có tin nào ở đây.").append("</p>");
        } else {
            b.append("<ul class=\"ds\">");
            for (var c : rows.items()) {
                b.append("<li><a href=\"/hop-thu/").append(c.id()).append("\"><span class=\"ten\">").append(esc(c.contact()))
                        .append(c.needsHuman() ? " <b class=\"can\">Cần người trả lời</b>" : "").append("</span><time>").append(time(c.lastAt()))
                        .append("</time><span class=\"tin\">").append(esc(c.snippet() == null ? "Tin đã quá hạn lưu" : c.snippet()))
                        .append("</span><span class=\"tk\">").append(source(c)).append("</span></a></li>");
            }
            b.append("</ul>");
        }
        String base = "/hop-thu?" + (account == null ? "" : "tk=" + account + "&amp;") + "trang=";
        b.append("<p class=\"trang\">").append(p > 1 ? "<a href=\"" + base + (p - 1) + "\">Mới hơn</a>" : "")
                .append(rows.more() && p < MAX_PAGE ? "<a href=\"" + base + (p + 1) + "\">Cũ hơn</a>" : "").append("</p></main>");
        return html(200, "Hộp thư", b.toString());
    }

    @GetMapping("/hop-thu/{id}")
    public ResponseEntity<String> conversation(
            @CookieValue(name = WebLogin.COOKIE, required = false) String session,
            @PathVariable long id,
            @RequestParam(name = "truoc", required = false) Long before) {
        if (!login.valid(session)) {
            return redirect("/dang-nhap", null);
        }
        var found = inbox.conversation(id);
        if (found.isEmpty()) {
            return html(404, "Không tìm thấy", "<main><p class=\"trong\">Không có cuộc trò chuyện này.</p><p><a href=\"/hop-thu\">Về hộp thư</a></p></main>");
        }
        var c = found.get();
        var page = inbox.messages(id, before);
        List<InboxQueries.Message> oldestFirst = page.items().reversed();
        var b = new StringBuilder("<header><a href=\"/hop-thu\">Hộp thư</a><div><h1>").append(esc(c.contact())).append("</h1><span class=\"tk\">")
                .append(source(c)).append("</span></div></header><main>");
        if (page.more()) {
            b.append("<p class=\"trang\"><a href=\"/hop-thu/").append(id).append("?truoc=").append(oldestFirst.getFirst().id()).append("\">Xem tin cũ hơn</a></p>");
        }
        if (oldestFirst.isEmpty()) {
            b.append("<p class=\"trong\">Không có tin nào.</p>");
        }
        b.append("<ol class=\"chat\">");
        for (var m : oldestFirst) {
            b.append("<li><p>").append(esc(m.body())).append("</p><time>").append(time(m.sentAt())).append("</time></li>");
        }
        b.append("</ol>");
        if (before != null) {
            b.append("<p class=\"trang\"><a href=\"/hop-thu/").append(id).append("\">Về tin mới nhất</a></p>");
        }
        b.append("<p class=\"ghi\">Trang này chỉ để xem và chỉ có tin chữ khách gửi tới. Muốn trả lời, hãy mở ứng dụng ")
                .append(platform(c.platform())).append(".</p></main>");
        return html(200, c.contact(), b.toString());
    }

    private static String loginForm(String error) {
        return "<main><h1>Hộp thư chung</h1>" + error + "<form method=\"post\" action=\"/dang-nhap\" class=\"dn\"><label for=\"ma\">Mã quản trị</label>"
                + "<input id=\"ma\" name=\"ma\" type=\"password\" autocomplete=\"current-password\" required><button>Đăng nhập</button></form></main>";
    }

    /** Chỉ đổi các ký tự đặc biệt của HTML, giữ nguyên chữ có dấu. */
    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s, "UTF-8");
    }

    private static String tab(String href, String name, boolean on) {
        return "<a href=\"" + href + "\"" + (on ? " aria-current=\"page\"" : "") + ">" + esc(name) + "</a>";
    }

    private static String source(InboxQueries.Conversation c) {
        return platform(c.platform()) + " · " + esc(c.account());
    }

    private static String platform(String p) {
        return esc(PLATFORM.getOrDefault(p, p));
    }

    private static String time(Instant t) {
        return t == null ? "" : TIME.format(t);
    }

    private static ResponseCookie cookie(String value, Duration age, HttpServletRequest req) {
        return ResponseCookie.from(WebLogin.COOKIE, value).httpOnly(true).secure(req.isSecure()).sameSite("Strict").path("/").maxAge(age).build();
    }

    private static ResponseEntity<String> redirect(String to, ResponseCookie cookie) {
        var r = ResponseEntity.status(303).location(URI.create(to));
        if (cookie != null) {
            r.header(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        return r.build();
    }

    private static ResponseEntity<String> html(int status, String title, String body) {
        return ResponseEntity.status(status).contentType(MediaType.parseMediaType("text/html;charset=UTF-8")).body(
                "<!doctype html><html lang=\"vi\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>"
                        + esc(title) + "</title><link rel=\"stylesheet\" href=\"/hub.css\"></head><body>" + body + "</body></html>");
    }
}
