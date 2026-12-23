package vn.nexagnet.hub.web;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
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
import vn.nexagnet.hub.inbox.PhoneSync;

/**
 * Giao diện xem hộp thư: HTML dựng ở máy chủ, ưu tiên điện thoại, không script. CHỈ XEM, không có nút gửi;
 * nút duy nhất làm việc gì đó là "Đồng bộ tin cũ" (chỉ đọc tin từ điện thoại).
 * Mọi chữ lấy từ cơ sở dữ liệu đều qua esc vì nội dung tin là của người ngoài viết.
 */
@RestController
public class InboxPages {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(VN);
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm").withZone(VN);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter DAY_YEAR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String BACK_ICON = "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M15 5l-7 7 7 7\"/></svg>";
    private static final String PERSON_ICON = "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><circle cx=\"12\" cy=\"8.5\" r=\"3.5\"/><path d=\"M5 19.5c.8-3.6 3.6-5.5 7-5.5s6.2 1.9 7 5.5\"/></svg>";
    private static final String CHAT_ICON = "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M4 5.5h16v11H10l-4.5 3.5v-3.5H4z\"/></svg>";
    private static final Map<String, String> PLATFORM = Map.of("zalo", "Zalo", "telegram", "Telegram", "email", "Email");
    private static final String MARK = "<span class=\"dau-hieu\" aria-hidden=\"true\">ADH</span>";
    private static final int MAX_PAGE = 1000;
    /** Mã cuộc trò chuyện đang định mở lúc bị đưa đi đăng nhập, để đăng nhập xong quay lại đúng chỗ. */
    static final String TARGET = "hub_ve_lai";

    private final InboxQueries inbox;
    private final PhoneSync phoneSync;
    private final WebLogin login;
    private final AdhLogin adh;

    public InboxPages(InboxQueries inbox, PhoneSync phoneSync, WebLogin login, AdhLogin adh) {
        this.inbox = inbox;
        this.phoneSync = phoneSync;
        this.login = login;
        this.adh = adh;
    }

    @GetMapping("/")
    public ResponseEntity<String> home() {
        return redirect("/hop-thu", null);
    }

    @GetMapping("/dang-nhap")
    public ResponseEntity<String> loginPage(HttpServletRequest req) {
        if (!login.enabled()) {
            return html(503, "Chưa bật", "vao", "<main>" + MARK + "<h1>Hộp thư chưa bật</h1><p>Máy chủ chưa đặt mã quản trị (HUB_ADMIN_TOKEN, từ "
                    + WebLogin.MIN_TOKEN + " ký tự).</p></main>");
        }
        return html(200, "Đăng nhập", "vao", loginForm("", req));
    }

    /** Sang adh xin vé. Đã đăng nhập adh sẵn thì quay lại ngay, không phải gõ gì. */
    @GetMapping("/dang-nhap/adh")
    public ResponseEntity<String> askAdh(@CookieValue(name = AdhLogin.COOKIE, required = false) String current, HttpServletRequest req) {
        var url = adh.adhFor(req);
        if (url.isEmpty() || !login.enabled()) {
            return redirect("/dang-nhap", null);
        }
        String nonce = adh.nonce(current);
        return redirect(adh.askUrl(url.get(), req, nonce).toString(), askCookie(nonce, AdhLogin.COOKIE_TTL, req));
    }

    /** adh đưa trình duyệt về đây kèm vé. Vé hỏng thì dừng ở trang đăng nhập, không tự xin lại, để không chạy vòng. */
    @GetMapping("/dang-nhap/ve")
    public ResponseEntity<String> fromAdh(
            @CookieValue(name = WebLogin.COOKIE, required = false) String session,
            @CookieValue(name = AdhLogin.COOKIE, required = false) String nonce,
            @CookieValue(name = TARGET, required = false) String target,
            @RequestParam(name = "ve", required = false) String ticket, HttpServletRequest req) {
        if (login.valid(session)) {
            return redirect(after(target), null);
        }
        if (!login.enabled() || !adh.valid(ticket, nonce, req)) {
            return html(401, "Đăng nhập", "vao", loginForm("<p class=\"loi\" role=\"alert\">Chưa vào được bằng tài khoản adh. Hãy bấm nút bên dưới để thử lại.</p>", req));
        }
        var ok = redirect(after(target), cookie(login.newSession(), WebLogin.TTL, req));
        return ResponseEntity.status(ok.getStatusCode()).headers(ok.getHeaders())
                .header(HttpHeaders.SET_COOKIE, askCookie("", Duration.ZERO, req).toString()).build();
    }

    @PostMapping("/dang-nhap")
    public ResponseEntity<String> login(@RequestParam(name = "ma", required = false) String token,
            @CookieValue(name = TARGET, required = false) String target, HttpServletRequest req) {
        String from = req.getRemoteAddr();
        if (login.blocked(from)) {
            return html(429, "Đăng nhập", "vao", loginForm("<p class=\"loi\" role=\"alert\">Nhập sai quá nhiều lần. Hãy thử lại sau "
                    + WebLogin.LOCK.toMinutes() + " phút.</p>", req));
        }
        if (!login.correct(token)) {
            login.failed(from);
            return html(401, "Đăng nhập", "vao", loginForm("<p class=\"loi\" role=\"alert\">Mã quản trị không đúng.</p>", req));
        }
        return redirect(after(target), cookie(login.newSession(), WebLogin.TTL, req));
    }

    @PostMapping("/dang-xuat")
    public ResponseEntity<String> logout(HttpServletRequest req) {
        return redirect("/dang-nhap", cookie("", Duration.ZERO, req));
    }

    @GetMapping("/hop-thu")
    public ResponseEntity<String> conversations(
            @CookieValue(name = WebLogin.COOKIE, required = false) String session,
            @RequestParam(name = "tk", required = false) Long account,
            @RequestParam(name = "moi", defaultValue = "false") boolean everyone,
            @RequestParam(name = "trang", defaultValue = "1") int page, HttpServletRequest req) {
        if (!login.valid(session)) {
            return toLogin(req, null);
        }
        return html(200, "Hộp thư", "app", topBar() + "<div class=\"hop\">" + list(new View(account, !everyone, page), null)
                + "<main class=\"khung cho\"><p class=\"trong\">" + CHAT_ICON + "Chọn một cuộc trò chuyện để xem tin.</p></main></div>");
    }

    /** Cột danh sách. {@code open} là cuộc trò chuyện đang mở bên cạnh (chỉ hiện cùng nhau trên màn rộng). */
    private String list(View v, Long open) {
        Long account = v.account();
        var accounts = inbox.accounts();
        var rows = inbox.conversations(account, v.customerWrote(), v.page());
        var today = LocalDate.now(VN);
        var b = new StringBuilder("<section class=\"cot\" aria-label=\"Danh sách cuộc trò chuyện\">");
        if (accounts.size() > 1) {
            b.append("<nav aria-label=\"Tài khoản\">").append(tab(new View(null, v.customerWrote(), 1), "Tất cả", account == null));
            for (var a : accounts) {
                b.append(tab(new View(a.id(), v.customerWrote(), 1), a.name(), account != null && account == a.id()));
            }
            b.append("</nav>");
        }
        b.append("<nav class=\"loc\" aria-label=\"Lọc\">").append(tab(new View(account, true, 1), "Khách có nhắn", v.customerWrote()))
                .append(tab(new View(account, false, 1), "Mọi cuộc trò chuyện", !v.customerWrote())).append("</nav>");
        if (rows.items().isEmpty()) {
            b.append("<p class=\"trong\">").append(CHAT_ICON).append(accounts.isEmpty() ? "Chưa khai báo tài khoản nào." : v.customerWrote() ? "Chưa có khách nào nhắn." : "Chưa có tin nào ở đây.").append("</p>");
        } else {
            b.append("<ul class=\"ds\">");
            for (var c : rows.items()) {
                boolean waiting = c.snippet() != null && !c.lastFromShop();
                b.append("<li").append(waiting ? " class=\"khach\"" : "").append("><a href=\"").append(v.link("/hop-thu/" + c.id(), null)).append('"')
                        .append(open != null && open == c.id() ? " aria-current=\"page\"" : "").append('>').append(avatar(c))
                        .append("<span class=\"ten\">").append(esc(c.contact())).append("</span>").append(shortTime(c.lastAt(), today))
                        .append("<span class=\"tin\">").append(c.snippet() == null ? "Tin đã quá hạn lưu" : (c.lastFromShop() ? "Shop: " : "") + esc(c.snippet())).append("</span>");
                if (c.needsHuman() || c.nameFromOrder() || (account == null && accounts.size() > 1)) {
                    b.append("<span class=\"phu-de\">").append(c.needsHuman() ? "<b class=\"can\">Cần người trả lời</b>" : "")
                            .append(account == null && accounts.size() > 1 ? "<span class=\"nhan\">" + esc(c.account()) + "</span>" : "")
                            .append(c.nameFromOrder() ? "<span class=\"nhan\">Tên trên đơn</span>" : "").append("</span>");
                }
                b.append("</a></li>");
            }
            b.append("</ul>");
        }
        if (v.page() > 1 || rows.more()) {
            b.append("<p class=\"trang\">").append(v.page() > 1 ? "<a href=\"" + v.at(v.page() - 1).link("/hop-thu", null) + "\">Mới hơn</a>" : "<span></span>")
                    .append(rows.more() && v.page() < MAX_PAGE ? "<a href=\"" + v.at(v.page() + 1).link("/hop-thu", null) + "\">Cũ hơn</a>" : "").append("</p>");
        }
        return b.append("</section>").toString();
    }

    @GetMapping("/hop-thu/{id}")
    public ResponseEntity<String> conversation(
            @CookieValue(name = WebLogin.COOKIE, required = false) String session,
            @PathVariable long id,
            @RequestParam(name = "truoc", required = false) Long before,
            @RequestParam(name = "tk", required = false) Long account,
            @RequestParam(name = "moi", defaultValue = "false") boolean everyone,
            @RequestParam(name = "trang", defaultValue = "1") int listPage, HttpServletRequest req) {
        if (!login.valid(session)) {
            return toLogin(req, id);
        }
        var found = inbox.conversation(id);
        if (found.isEmpty()) {
            return html(404, "Không tìm thấy", "", topBar() + "<main class=\"hep\"><p class=\"trong\">Không có cuộc trò chuyện này.</p><p><a href=\"/hop-thu\">Về hộp thư</a></p></main>");
        }
        var c = found.get();
        var page = inbox.messages(id, before);
        List<InboxQueries.Message> oldestFirst = page.items().reversed();
        var v = new View(account, !everyone, listPage);
        var b = new StringBuilder(topBar()).append("<div class=\"hop\">").append(list(v, id))
                .append("<main class=\"khung\"><header class=\"dau\"><a class=\"lui\" href=\"").append(v.link("/hop-thu", null)).append("\" aria-label=\"Về danh sách\">")
                .append(BACK_ICON).append("</a>").append(avatar(c)).append("<div><h1>").append(esc(c.contact())).append("</h1><span class=\"tk\">").append(source(c)).append(nameNote(c))
                .append("</span></div></header><div class=\"cuon\" tabindex=\"0\" role=\"region\" aria-label=\"Tin nhắn\"><div class=\"trong-cuon\">");
        if (page.more()) {
            b.append("<p class=\"trang giua\"><a href=\"").append(v.link("/hop-thu/" + id, oldestFirst.getFirst().id())).append("\">Xem tin cũ hơn</a></p>");
        }
        b.append(oldestFirst.isEmpty() ? "<p class=\"trong\">Không có tin nào.</p>" : bubbles(oldestFirst));
        if (before != null) {
            b.append("<p class=\"trang giua\"><a href=\"").append(v.link("/hop-thu/" + id, null)).append("\">Về tin mới nhất</a></p>");
        }
        b.append("</div></div><p class=\"ghi\">Chỉ để xem, chỉ có tin chữ. Muốn trả lời, hãy mở ").append(platform(c.platform())).append(".</p></main></div>");
        return html(200, c.contact(), "app mo", b.toString());
    }

    /** Vạch ngày, rồi các tin; giờ chỉ hiện ở tin cuối của một nhóm cùng người gửi trong cùng một phút. */
    private static String bubbles(List<InboxQueries.Message> oldestFirst) {
        var today = LocalDate.now(VN);
        var b = new StringBuilder("<ol class=\"chat\">");
        for (int i = 0; i < oldestFirst.size(); i++) {
            var m = oldestFirst.get(i);
            var prev = i == 0 ? null : oldestFirst.get(i - 1);
            var next = i + 1 == oldestFirst.size() ? null : oldestFirst.get(i + 1);
            if (prev == null || !day(prev.sentAt()).equals(day(m.sentAt()))) {
                b.append("<li class=\"ngay\"><span>").append(dayName(day(m.sentAt()), today, true)).append("</span></li>");
            }
            b.append(m.fromShop() ? "<li class=\"shop\"><p><span class=\"an\">Shop: </span>" : "<li><p>").append(esc(m.body())).append("</p>");
            if (next == null || next.fromShop() != m.fromShop() || !TIME.format(next.sentAt()).equals(TIME.format(m.sentAt()))) {
                b.append("<time datetime=\"").append(m.sentAt()).append("\">").append(HOUR.format(m.sentAt())).append("</time>");
            }
            b.append("</li>");
        }
        return b.append("</ol>").toString();
    }

    @GetMapping("/dong-bo")
    public ResponseEntity<String> syncPage(@CookieValue(name = WebLogin.COOKIE, required = false) String session, HttpServletRequest req) {
        if (!login.valid(session)) {
            return toLogin(req, null);
        }
        var b = new StringBuilder(topBar() + "<main class=\"hep\"><h1>Đồng bộ tin cũ</h1>"
                + "<p>Lấy tin chữ trong 90 ngày gần nhất giữa shop và khách đã được mời, cả hai chiều. Không gửi gì cho khách.</p>"
                + "<ol class=\"buoc\"><li>Mở sẵn ứng dụng Zalo trên điện thoại đang đăng nhập đúng tài khoản đó.</li><li>Bấm nút bên dưới.</li>"
                + "<li>Trên điện thoại, bấm <b>Đồng bộ ngay</b>. Có thể phải bấm vài lần.</li></ol>");
        boolean running = false;
        var accounts = phoneSync.accounts();
        if (accounts.isEmpty()) {
            b.append("<p class=\"trong\">Chưa bật cho tài khoản nào.</p>");
        }
        for (var a : accounts) {
            var run = phoneSync.latest(a.id());
            boolean active = run.isPresent() && run.get().active();
            running |= active;
            b.append("<section class=\"the\"><h2>").append(esc(a.name())).append("</h2><p role=\"status\">").append(run.map(InboxPages::syncState).orElse("Chưa đồng bộ lần nào."))
                    .append("</p>").append(active ? "" : "<form method=\"post\" action=\"/dong-bo\"><input type=\"hidden\" name=\"tk\" value=\"" + a.id()
                            + "\"><button>Đồng bộ tin cũ</button></form>").append("</section>");
        }
        b.append("<p class=\"trang\"><a href=\"/dong-bo\">").append(running ? "Trang tự cập nhật mỗi 10 giây" : "Xem lại trạng thái").append("</a></p>")
                .append("<p class=\"ghi\">Mỗi tài khoản cách nhau ít nhất 10 phút giữa hai lần bấm.</p></main>");
        var page = html(200, "Đồng bộ tin cũ", "", b.toString());
        return running ? ResponseEntity.status(200).headers(page.getHeaders()).header("Refresh", "10").body(page.getBody()) : page;
    }

    /** Trang ngoài không bấm hộ được: cookie SameSite=Lax, và SecurityHeaders từ chối POST từ địa chỉ khác. */
    @PostMapping("/dong-bo")
    public ResponseEntity<String> startSync(@CookieValue(name = WebLogin.COOKIE, required = false) String session, @RequestParam("tk") long account) {
        if (!login.valid(session)) {
            return redirect("/dang-nhap", null);
        }
        if (!phoneSync.request(account)) {
            return html(409, "Chưa đồng bộ được", "", topBar() + "<main class=\"hep\"><p>Tài khoản này chưa được bật, đang đồng bộ, hoặc vừa bấm chưa đủ 10 phút.</p><p><a href=\"/dong-bo\">Quay lại</a></p></main>");
        }
        return redirect("/dong-bo", null);
    }

    private static String syncState(PhoneSync.Run r) {
        String text = switch (r.status()) {
            case "requested" -> "Đang chờ bộ nối nhận việc (khoảng 20 giây).";
            case "running", "waiting_phone" -> "<b class=\"can\">Mở Zalo trên điện thoại và bấm Đồng bộ ngay.</b>";
            case "receiving" -> "Điện thoại đang chuyển tin.";
            case "done" -> "Đã xong" + (r.chats() == null ? "." : ", " + r.chats() + " cuộc trò chuyện.");
            default -> "<span class=\"loi\">" + esc(syncError(r.error())) + "</span>";
        };
        return text + (r.received() > 0 ? " Đã nhận " + r.received() + " tin." : "") + " <time>" + time(r.updatedAt()) + "</time>";
    }

    private static String syncError(String code) {
        String c = code == null ? "" : code;
        if (c.startsWith("ZALO_TU_CHOI")) {
            return "Zalo không cho đồng bộ qua bộ nối này, có thể vì máy chủ đặt ở nước ngoài (" + c + ").";
        }
        return switch (c) {
            case "TU_CHOI" -> "Trên điện thoại đã bấm từ chối.";
            case "HET_GIO_CHO_BAM" -> "Quá 5 phút chưa ai bấm Đồng bộ ngay trên điện thoại, hoặc Zalo không hiện thông báo.";
            case "DIEN_THOAI_BAN" -> "Điện thoại đang bận đồng bộ việc khác.";
            case "DIEN_THOAI_HET_CHO" -> "Điện thoại sắp hết bộ nhớ.";
            case "DIEN_THOAI_DANG_XUAT" -> "Điện thoại đã đăng xuất tài khoản này.";
            case "DIEN_THOAI_IM_LANG" -> "Điện thoại ngừng chuyển giữa chừng. Hãy giữ Zalo mở trên màn hình rồi bấm lại.";
            case "BO_NOI_IM_LANG" -> "Bộ nối không nhận việc: chưa bật đồng bộ, đang dừng hoặc mất kết nối.";
            case "MAT_KET_NOI" -> "Bộ nối mất kết nối với Zalo giữa chừng.";
            case "THIEU_THU_VIEN" -> "Bộ nối chưa cài thư viện đồng bộ.";
            default -> "Đồng bộ bị lỗi (" + c + ").";
        };
    }

    /** Chỉ dùng cho trang mở bằng GET: CSP form-action 'self' chặn chuyển sang adh sau khi gửi biểu mẫu. */
    private ResponseEntity<String> toLogin(HttpServletRequest req, Long conversation) {
        // Không định mở cuộc nào thì xóa mã cũ, kẻo đăng nhập xong nhảy vào cuộc trò chuyện của lần trước.
        var target = loginCookie(TARGET, conversation == null ? "" : conversation.toString(), conversation == null ? Duration.ZERO : AdhLogin.COOKIE_TTL, req);
        return redirect(adh.adhFor(req).isPresent() && login.enabled() ? "/dang-nhap/adh" : "/dang-nhap", target);
    }

    /** Chỉ nhận mã số, nên cookie bị sửa cũng không đưa được người dùng ra trang khác. */
    private static String after(String target) {
        return target != null && target.matches("[0-9]{1,18}") ? "/hop-thu/" + target : "/hop-thu";
    }

    private String loginForm(String error, HttpServletRequest req) {
        String form = "<form method=\"post\" action=\"/dang-nhap\" class=\"dn\"><label for=\"ma\">Mã quản trị</label>"
                + "<input id=\"ma\" name=\"ma\" type=\"password\" autocomplete=\"current-password\" required><button>Đăng nhập</button></form>";
        if (adh.adhFor(req).isPresent()) {
            form = "<p>Dùng chung tài khoản với trang quản trị adh.</p><p><a class=\"nut\" href=\"/dang-nhap/adh\">Đăng nhập bằng tài khoản adh</a></p>"
                    + "<details class=\"phu\"><summary>adh đang hỏng? Dùng mã quản trị</summary>" + form + "</details>";
        }
        return "<main>" + MARK + "<h1>Hộp thư chung</h1>" + error + form + "</main>";
    }

    /** Chỉ đổi các ký tự đặc biệt của HTML, giữ nguyên chữ có dấu. */
    private static String esc(String s) {
        return HtmlUtils.htmlEscape(s, "UTF-8");
    }

    private static String tab(View v, String name, boolean on) {
        return "<a href=\"" + v.link("/hop-thu", null) + "\"" + (on ? " aria-current=\"page\"" : "") + ">" + esc(name) + "</a>";
    }

    private static String source(InboxQueries.Conversation c) {
        return platform(c.platform()) + " · " + esc(c.account());
    }

    /** Nói rõ tên nào là tên trên đơn: đang hiện tên trên đơn, hoặc tên trên đơn khác tên nền tảng. */
    private static String nameNote(InboxQueries.Conversation c) {
        if (c.nameFromOrder()) {
            return " · Tên trên đơn";
        }
        return c.orderName() == null || c.orderName().equalsIgnoreCase(c.contact()) ? "" : " · Tên trên đơn: " + esc(c.orderName());
    }

    private static String platform(String p) {
        return esc(PLATFORM.getOrDefault(p, p));
    }

    /** Thanh đầu trang chung; ở trang một cuộc trò chuyện trên điện thoại thì ẩn để nhường chỗ cho tin. */
    private String topBar() {
        return "<header class=\"thanh\"><a class=\"hieu\" href=\"/hop-thu\">" + MARK + "<span>Hộp thư</span></a>"
                + (phoneSync.accounts().isEmpty() ? "" : "<a class=\"phu-thanh\" href=\"/dong-bo\">Đồng bộ tin cũ</a>")
                + "<form method=\"post\" action=\"/dang-xuat\"><button>Đăng xuất</button></form></header>";
    }

    /** Cách đang xem danh sách, giữ nguyên trong mọi liên kết: tài khoản (null là mọi tài khoản), chỉ cuộc có khách nhắn
     * (mặc định, để tin tự động của shop không che tin khách), trang. */
    private record View(Long account, boolean customerWrote, int page) {

        View {
            page = Math.max(1, Math.min(page, MAX_PAGE));
        }

        View at(int newPage) {
            return new View(account, customerWrote, newPage);
        }

        /** Chỉ ghép số nên không cần esc. */
        String link(String path, Long before) {
            var q = new StringJoiner("&amp;", "?", "").setEmptyValue("");
            if (account != null) {
                q.add("tk=" + account);
            }
            if (!customerWrote) {
                q.add("moi=true");
            }
            if (page > 1) {
                q.add("trang=" + page);
            }
            if (before != null) {
                q.add("truoc=" + before);
            }
            return path + q;
        }
    }

    /** Ô tròn chữ cái đầu của tên gọi (chữ cuối trong tên tiếng Việt); chưa có tên thì hình người. Màu cố định theo cuộc trò chuyện. */
    private static String avatar(InboxQueries.Conversation c) {
        String[] words = c.contact().strip().split("\\s+");
        int first = words[words.length - 1].isEmpty() ? 0 : words[words.length - 1].codePointAt(0);
        String mark = c.named() && Character.isLetter(first) ? esc(Character.toString(Character.toUpperCase(first))) : PERSON_ICON;
        return "<span class=\"mat m" + c.id() % 5 + "\" aria-hidden=\"true\">" + mark + "</span>";
    }

    private static LocalDate day(Instant t) {
        return LocalDate.ofInstant(t, VN);
    }

    private static String dayName(LocalDate d, LocalDate today, boolean full) {
        if (d.equals(today)) {
            return "Hôm nay";
        }
        if (d.equals(today.minusDays(1))) {
            return "Hôm qua";
        }
        return (full || d.getYear() != today.getYear() ? DAY_YEAR : DAY).format(d);
    }

    /** Giờ gọn cho danh sách: hôm nay thì giờ, trước đó thì ngày. */
    private static String shortTime(Instant t, LocalDate today) {
        if (t == null) {
            return "<time></time>";
        }
        return "<time datetime=\"" + t + "\">" + (day(t).equals(today) ? HOUR.format(t) : dayName(day(t), today, false)) + "</time>";
    }

    private static String time(Instant t) {
        return t == null ? "" : TIME.format(t);
    }

    private static ResponseCookie askCookie(String value, Duration age, HttpServletRequest req) {
        return loginCookie(AdhLogin.COOKIE, value, age, req);
    }

    private static ResponseCookie loginCookie(String name, String value, Duration age, HttpServletRequest req) {
        return ResponseCookie.from(name, value).httpOnly(true).secure(req.isSecure()).sameSite("Lax").path("/dang-nhap").maxAge(age).build();
    }

    /** Lax chứ không Strict: mở hộp thư từ link trong Zalo hay từ adh thì vẫn còn đăng nhập. Mọi trang GET đều chỉ đọc. */
    private static ResponseCookie cookie(String value, Duration age, HttpServletRequest req) {
        return ResponseCookie.from(WebLogin.COOKIE, value).httpOnly(true).secure(req.isSecure()).sameSite("Lax").path("/").maxAge(age).build();
    }

    private static ResponseEntity<String> redirect(String to, ResponseCookie cookie) {
        var r = ResponseEntity.status(303).location(URI.create(to));
        if (cookie != null) {
            r.header(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        return r.build();
    }

    private static ResponseEntity<String> html(int status, String title, String css, String body) {
        return ResponseEntity.status(status).contentType(MediaType.parseMediaType("text/html;charset=UTF-8")).body(
                "<!doctype html><html lang=\"vi\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>"
                        + esc(title) + "</title><link rel=\"stylesheet\" href=\"/hub.css\"></head><body class=\"" + css + "\">" + body + "</body></html>");
    }
}
