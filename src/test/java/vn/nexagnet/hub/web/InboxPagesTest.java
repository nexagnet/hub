package vn.nexagnet.hub.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import vn.nexagnet.hub.inbox.InboxQueries;
import vn.nexagnet.hub.inbox.PhoneSync;
import vn.nexagnet.hub.inbox.TestDb;

class InboxPagesTest {

    private static final String TOKEN = "ma-quan-tri-gia-chi-de-thu-123";
    private static final Instant NOW = Instant.parse("2026-12-23T03:00:00Z");

    private JdbcClient jdbc;
    private MockMvc mvc;
    private Instant now = NOW;
    private final WebLogin login = new WebLogin(TOKEN, new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    });

    private static final String KHÓA = "khoa-gia-chi-de-thu-0123456789abcdef";
    private AdhLogin adh = new AdhLogin("", "", Clock.systemUTC());

    @BeforeEach
    void chuẩnBị() throws Exception {
        jdbc = TestDb.clean();
        mvc = mvc(login);
    }

    private MockMvc mvc(WebLogin l) {
        return MockMvcBuilders.standaloneSetup(new InboxPages(new InboxQueries(jdbc), new PhoneSync(jdbc, "zalo-1"), l, adh)).addFilters(new SecurityHeaders()).build();
    }

    private void cuộcTròChuyện(int account, String name, int messages, String body) {
        jdbc.sql("INSERT INTO channel_account (workspace_id, platform, external_key, display_name) VALUES (1,'zalo','zalo-' || :a,'Tài khoản ' || :a) ON CONFLICT DO NOTHING")
                .param("a", account).update();
        long acc = jdbc.sql("SELECT id FROM channel_account WHERE external_key = 'zalo-' || :a").param("a", account).query(Long.class).single();
        long who = jdbc.sql("INSERT INTO identity (workspace_id, account_id, external_id, display_name) VALUES (1,:acc,'999000' || (SELECT count(*) FROM identity),:n) RETURNING id")
                .param("acc", acc).param("n", name).query(Long.class).single();
        jdbc.sql("""
                WITH c AS (INSERT INTO conversation (workspace_id, account_id, identity_id, last_message_at) VALUES (1, :acc, :who, now()) RETURNING id)
                INSERT INTO message (workspace_id, conversation_id, account_id, direction, kind, sender_kind, external_msg_id, body, sent_at)
                SELECT 1, c.id, :acc, 'in', 'text', 'customer', :who || '-' || g, :body || ' số ' || g || '.', timestamptz '2026-12-20 10:00Z' + make_interval(mins => g)
                FROM c, generate_series(1, :n) g
                """).param("acc", acc).param("who", who).param("body", body).param("n", messages).update();
    }

    private MockHttpServletResponse xem(String url) throws Exception {
        return mvc.perform(get(url).cookie(new Cookie(WebLogin.COOKIE, login.newSession()))).andReturn().getResponse();
    }

    private String trang(String url) throws Exception {
        var r = xem(url);
        assertEquals(200, r.getStatus());
        return r.getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void chưaĐăngNhậpThìVềTrangĐăngNhậpKhôngLộTin() throws Exception {
        cuộcTròChuyện(1, "An", 1, "bí mật");
        for (String url : new String[] {"/hop-thu", "/hop-thu/1"}) {
            for (String c : new String[] {null, "", "x", ".", "9999999999.sai", "1.abc"}) {
                var req = get(url);
                if (c != null) {
                    req.cookie(new Cookie(WebLogin.COOKIE, c));
                }
                var r = mvc.perform(req).andReturn().getResponse();
                assertEquals(303, r.getStatus());
                assertEquals("/dang-nhap", r.getHeader("Location"));
                assertEquals("", r.getContentAsString());
            }
        }
    }

    @Test
    void đăngNhậpĐúngSaiVàĐăngXuất() throws Exception {
        assertEquals(401, mvc.perform(post("/dang-nhap").param("ma", "sai")).andReturn().getResponse().getStatus());
        assertEquals(401, mvc.perform(post("/dang-nhap")).andReturn().getResponse().getStatus());
        var ok = mvc.perform(post("/dang-nhap").param("ma", TOKEN).secure(true)).andReturn().getResponse();
        assertEquals(303, ok.getStatus());
        String cookie = ok.getHeader("Set-Cookie");
        assertTrue(cookie.contains("HttpOnly") && cookie.contains("SameSite=Lax") && cookie.contains("Secure"));
        assertFalse(cookie.contains(TOKEN));
        assertTrue(mvc.perform(post("/dang-xuat")).andReturn().getResponse().getHeader("Set-Cookie").contains("Max-Age=0"));
    }

    @Test
    void phiênHếtHạnHoặcĐổiMãThìMấtHiệuLực() {
        String s = login.newSession();
        assertTrue(login.valid(s));
        assertFalse(new WebLogin(TOKEN, Clock.fixed(NOW.plus(Duration.ofDays(31)), ZoneOffset.UTC)).valid(s));
        assertFalse(new WebLogin(TOKEN + "-mới", Clock.fixed(NOW, ZoneOffset.UTC)).valid(s));
    }

    @Test
    void chưaĐặtMãHoặcMãNgắnThìTắt() throws Exception {
        for (String t : new String[] {"", "ngắn"}) {
            MockMvc off = mvc(new WebLogin(t, Clock.systemUTC()));
            assertEquals(503, off.perform(get("/dang-nhap")).andReturn().getResponse().getStatus());
            assertEquals(401, off.perform(post("/dang-nhap").param("ma", t)).andReturn().getResponse().getStatus());
        }
    }

    @Test
    void nộiDungKháchViếtKhôngChạyĐượcMã() throws Exception {
        cuộcTròChuyện(1, "<b>An</b>", 1, "<script>alert(1)</script>\"'");
        for (String url : new String[] {"/hop-thu", "/hop-thu/1"}) {
            var r = xem(url);
            String html = r.getContentAsString(StandardCharsets.UTF_8);
            assertFalse(html.contains("<script") || html.contains("<b>An"), url);
            assertTrue(html.contains("&lt;script&gt;"));
            assertEquals(SecurityHeaders.CSP, r.getHeader("Content-Security-Policy"));
            assertEquals("no-store", r.getHeader("Cache-Control"));
        }
    }

    @Test
    void kháchChưaCóTênKhôngHiệnMãZalo() throws Exception {
        cuộcTròChuyện(1, null, 1, "alo");
        String html = trang("/hop-thu");
        assertTrue(html.contains("Khách 1"));
        assertFalse(html.contains("999000"));
    }

    @Test
    void ưuTiênTênZaloRồiMớiTớiTênTrênĐơn() throws Exception {
        cuộcTròChuyện(1, null, 1, "alo");
        jdbc.sql("UPDATE identity SET order_name = 'Chị Hoa (đơn)'").update();
        assertTrue(trang("/hop-thu/1").contains("<h1>Chị Hoa (đơn)</h1><span class=\"tk\">Zalo · Tài khoản 1 · Tên trên đơn</span>"));
        assertTrue(trang("/hop-thu").contains("<span class=\"nhan\">Tên trên đơn</span>"));
        jdbc.sql("UPDATE identity SET display_name = 'Hoa Nguyễn'").update();
        String html = trang("/hop-thu/1");
        assertTrue(html.contains("<h1>Hoa Nguyễn</h1>") && html.contains("Tên trên đơn: Chị Hoa (đơn)"));
        assertFalse(trang("/hop-thu").contains("Tên trên đơn"));
    }

    @Test
    void lọcTheoTàiKhoảnVàSangTrang() throws Exception {
        for (int i = 1; i <= 31; i++) {
            cuộcTròChuyện(1, "Khách một " + i + ".", 1, "x");
        }
        cuộcTròChuyện(2, "Khách hai", 1, "x");
        assertTrue(trang("/hop-thu").contains("Khách hai"));
        String một = trang("/hop-thu?tk=1");
        assertFalse(một.contains("Khách hai"));
        assertTrue(một.contains("/hop-thu?tk=1&amp;trang=2") && một.contains("Khách một 31."));
        String cuối = trang("/hop-thu?tk=1&trang=2");
        assertTrue(cuối.contains("Khách một 1.") && !cuối.contains("Cũ hơn"));
        assertTrue(trang("/hop-thu?trang=-5").contains("Khách hai"));
    }

    @Test
    void xemTinCũHơnKhôngSótKhôngTrùng() throws Exception {
        cuộcTròChuyện(1, "An", 120, "tin");
        String mới = trang("/hop-thu/1");
        assertTrue(mới.contains("số 71.") && mới.contains("số 120.") && !mới.contains("số 70."));
        assertTrue(mới.lastIndexOf("số 71.") < mới.lastIndexOf("số 120."));
        String giữa = trang("/hop-thu/1?truoc=71");
        assertTrue(giữa.contains("số 21.") && giữa.contains("số 70.") && !giữa.contains("số 71.") && !giữa.contains("số 20."));
        String đầu = trang("/hop-thu/1?truoc=21");
        assertTrue(đầu.contains("số 1.") && đầu.contains("số 20.") && !đầu.contains("Xem tin cũ hơn"));
    }

    @Test
    void mởCuộcTròChuyệnVẫnGiữBộLọcVàTrangDanhSách() throws Exception {
        for (int i = 1; i <= 31; i++) {
            cuộcTròChuyện(1, "Lê Văn " + (char) ('A' + i % 26), 60, "x");
        }
        cuộcTròChuyện(2, "Khách hai", 1, "x");
        assertTrue(trang("/hop-thu?tk=1&trang=2").contains("href=\"/hop-thu/1?tk=1&amp;trang=2\""));
        String html = trang("/hop-thu/1?tk=1&trang=2");
        assertTrue(html.contains("href=\"/hop-thu/1?tk=1&amp;trang=2\" aria-current=\"page\""));
        assertTrue(html.contains("class=\"lui\" href=\"/hop-thu?tk=1&amp;trang=2\""));
        assertTrue(html.contains("/hop-thu/1?tk=1&amp;trang=2&amp;truoc=11"));
        assertFalse(html.contains("Khách hai"));
    }

    @Test
    void lọcCuộcCóKháchNhắn() throws Exception {
        cuộcTròChuyện(1, "Chỉ có tin mời", 1, "mời");
        cuộcTròChuyện(1, "Khách trả lời", 2, "x");
        jdbc.sql("UPDATE message SET direction = 'out', sender_kind = 'shop' WHERE body IN ('mời số 1.', 'x số 2.')").update();
        String mặcĐịnh = trang("/hop-thu");
        assertFalse(mặcĐịnh.contains("Chỉ có tin mời"));
        assertTrue(mặcĐịnh.contains("Khách trả lời") && mặcĐịnh.contains("href=\"/hop-thu?moi=true\""));
        String tấtCả = trang("/hop-thu?moi=true");
        assertTrue(tấtCả.contains("Chỉ có tin mời") && tấtCả.contains("href=\"/hop-thu/2?moi=true\""));
        assertTrue(trang("/hop-thu/2?moi=true").contains("Chỉ có tin mời"));
        assertTrue(trang("/hop-thu/1").contains("<h1>Chỉ có tin mời</h1>"), "mở thẳng một cuộc thì không phụ thuộc bộ lọc");
    }

    @Test
    void chiaNgàyVàGộpGiờCủaTinLiềnNhau() throws Exception {
        cuộcTròChuyện(1, "😀", 3, "tin");
        jdbc.sql("UPDATE message SET sent_at = CASE id WHEN 1 THEN timestamptz '2026-12-19 16:59Z' WHEN 2 THEN '2026-12-19 17:00:01Z' ELSE '2026-12-19 17:00:05Z' END").update();
        String html = trang("/hop-thu/1");
        html = html.substring(html.indexOf("<ol class=\"chat\">"));
        assertTrue(html.contains("<span>19/12/2026</span>") && html.contains("<span>20/12/2026</span>"), "ngày tính theo giờ Việt Nam");
        assertEquals(1, html.split("23:59</time>", -1).length - 1);
        assertEquals(1, html.split("00:00</time>", -1).length - 1);
    }

    @Test
    void khôngCóCuộcTròChuyệnThì404() throws Exception {
        assertEquals(404, xem("/hop-thu/12345").getStatus());
        assertEquals(400, xem("/hop-thu/abc").getStatus());
    }

    @Test
    void đồngBộTinCũ_CầnĐăngNhập_HiệnTrạngThái_VàPhânBiệtTinShop() throws Exception {
        cuộcTròChuyện(1, "An", 1, "alo");
        assertEquals("/dang-nhap", mvc.perform(get("/dong-bo")).andReturn().getResponse().getHeader("Location"));
        assertEquals("/dang-nhap", mvc.perform(post("/dong-bo").param("tk", "1")).andReturn().getResponse().getHeader("Location"));
        assertEquals(0, jdbc.sql("SELECT count(*) FROM phone_sync").query(Integer.class).single());
        assertTrue(trang("/dong-bo").contains("Chưa đồng bộ lần nào."));
        var phiên = new Cookie(WebLogin.COOKIE, login.newSession());
        assertEquals("/dong-bo", mvc.perform(post("/dong-bo").param("tk", "1").cookie(phiên)).andReturn().getResponse().getHeader("Location"));
        assertEquals(409, mvc.perform(post("/dong-bo").param("tk", "1").cookie(phiên)).andReturn().getResponse().getStatus());
        var đang = xem("/dong-bo");
        assertEquals("10", đang.getHeader("Refresh"));
        assertFalse(đang.getContentAsString(StandardCharsets.UTF_8).contains("<button>Đồng bộ"));
        jdbc.sql("UPDATE phone_sync SET status = 'failed', error = 'ZALO_TU_CHOI_17'").update();
        assertTrue(trang("/dong-bo").contains("máy chủ đặt ở nước ngoài"));
        jdbc.sql("UPDATE message SET direction = 'out', sender_kind = 'shop'").update();
        assertTrue(trang("/hop-thu/1").contains("<li class=\"shop\">"));
        assertTrue(trang("/hop-thu?moi=true").contains("Shop: alo"));
        assertTrue(trang("/hop-thu").contains("Chưa có khách nào nhắn."));
    }

    @Test
    void nhậpSaiNhiềuLầnThìKhóaTheoĐịaChỉ() throws Exception {
        for (int i = 0; i < WebLogin.MAX_FAILURES; i++) {
            assertEquals(401, đăngNhập("sai", "10.0.0.1"));
        }
        assertEquals(429, đăngNhập(TOKEN, "10.0.0.1"), "đang khóa thì mã đúng cũng phải chờ");
        assertEquals(303, đăngNhập(TOKEN, "10.0.0.2"), "địa chỉ khác không bị vạ lây");
        now = now.plus(WebLogin.LOCK);
        assertEquals(303, đăngNhập(TOKEN, "10.0.0.1"));
    }

    private int đăngNhập(String mã, String địaChỉ) throws Exception {
        return mvc.perform(post("/dang-nhap").param("ma", mã).with(r -> {
            r.setRemoteAddr(địaChỉ);
            return r;
        })).andReturn().getResponse().getStatus();
    }

    private MockHttpServletResponse hub(String url, Cookie... cookies) throws Exception {
        var req = get(java.net.URI.create("https://hub.vidu.vn:443" + url));
        if (cookies.length > 0) {
            req.cookie(cookies);
        }
        return mvc.perform(req).andReturn().getResponse();
    }

    private void bậtAdh() {
        adh = new AdhLogin(KHÓA, "https://adh.khac.vn, https://adh.vidu.vn", Clock.fixed(NOW, ZoneOffset.UTC));
        mvc = mvc(login);
    }

    private String vé(String nơi, long hạn, String nonce) {
        return hạn + "." + AdhLogin.sign(KHÓA, nơi, String.valueOf(hạn), AdhLogin.hash(nonce));
    }

    @Test
    void đăngNhậpBằngTàiKhoảnAdh() throws Exception {
        bậtAdh();
        assertEquals("/dang-nhap/adh", hub("/hop-thu").getHeader("Location"));
        var xin = hub("/dang-nhap/adh");
        Cookie c = xin.getCookie(AdhLogin.COOKIE);
        assertTrue(c.isHttpOnly() && c.getSecure());
        assertEquals("https://adh.vidu.vn/dang-nhap-hop-thu?hub=https://hub.vidu.vn&ma=" + AdhLogin.hash(c.getValue()), xin.getHeader("Location"));
        assertEquals(c.getValue(), hub("/dang-nhap/adh", c).getCookie(AdhLogin.COOKIE).getValue(), "mở hai tab vẫn cùng một mã");

        long hạn = NOW.getEpochSecond() + 60;
        var vào = hub("/dang-nhap/ve?ve=" + vé("https://hub.vidu.vn", hạn, c.getValue()), c);
        assertEquals("/hop-thu", vào.getHeader("Location"));
        assertEquals(0, vào.getCookie(AdhLogin.COOKIE).getMaxAge());
        assertEquals(200, hub("/hop-thu", vào.getCookie(WebLogin.COOKIE)).getStatus());
    }

    @Test
    void mởTừThôngBáoThìĐăngNhậpXongVềĐúngCuộcTròChuyện() throws Exception {
        bậtAdh();
        var đi = hub("/hop-thu/42");
        assertEquals("/dang-nhap/adh", đi.getHeader("Location"));
        Cookie nhớ = đi.getCookie(InboxPages.TARGET);
        assertTrue(nhớ.isHttpOnly() && nhớ.getSecure());
        Cookie c = hub("/dang-nhap/adh", nhớ).getCookie(AdhLogin.COOKIE);
        String vào = "/dang-nhap/ve?ve=" + vé("https://hub.vidu.vn", NOW.getEpochSecond() + 60, c.getValue());
        assertEquals("/hop-thu/42", hub(vào, c, nhớ).getHeader("Location"));
        assertEquals("/hop-thu/42", hub(vào, c, nhớ, new Cookie(WebLogin.COOKIE, login.newSession())).getHeader("Location"));
        for (String lạ : new String[] {"", "//la.vidu.vn", "1/../../x", "9".repeat(30)}) {
            assertEquals("/hop-thu", hub(vào, c, new Cookie(InboxPages.TARGET, lạ)).getHeader("Location"), lạ);
        }
        assertEquals(0, hub("/hop-thu").getCookie(InboxPages.TARGET).getMaxAge(), "mở trang chung thì quên cuộc của lần trước");
        var bằngMã = mvc.perform(post("/dang-nhap").param("ma", TOKEN).cookie(nhớ)).andReturn().getResponse();
        assertEquals("/hop-thu/42", bằngMã.getHeader("Location"));
    }

    @Test
    void véSaiThìKhôngVàoVàKhôngChạyVòng() throws Exception {
        bậtAdh();
        String nonce = "a".repeat(64);
        long giờ = NOW.getEpochSecond();
        Cookie c = new Cookie(AdhLogin.COOKIE, nonce);
        String đúng = vé("https://hub.vidu.vn", giờ + 60, nonce);
        assertEquals(303, hub("/dang-nhap/ve?ve=" + đúng, c).getStatus());
        for (String v : new String[] {"", "x", ".", vé("https://hub.vidu.vn", giờ, nonce), vé("https://hub.vidu.vn", giờ + 9999, nonce),
                vé("https://hub.khac.vn", giờ + 60, nonce), vé("https://hub.vidu.vn", giờ + 60, "b".repeat(64)), đúng.replaceFirst("^\\d+", "" + (giờ + 61))}) {
            var r = hub("/dang-nhap/ve?ve=" + v, c);
            assertEquals(401, r.getStatus(), v);
            assertEquals(null, r.getCookie(WebLogin.COOKIE));
        }
        assertEquals(401, hub("/dang-nhap/ve?ve=" + đúng).getStatus(), "trình duyệt khác cầm vé thì không vào được");
        assertEquals(401, hub("/dang-nhap/ve", c).getStatus());
    }

    @Test
    void mãQuảnTrịVẫnLàĐườngDựPhòng() throws Exception {
        bậtAdh();
        String html = hub("/dang-nhap").getContentAsString(StandardCharsets.UTF_8);
        assertTrue(html.contains("href=\"/dang-nhap/adh\"") && html.contains("name=\"ma\""));
        assertEquals("/dang-nhap", mvc.perform(get("/hop-thu")).andReturn().getResponse().getHeader("Location"), "địa chỉ lạ thì không sang adh");
        adh = new AdhLogin("ngắn", "https://adh.vidu.vn", Clock.systemUTC());
        mvc = mvc(login);
        assertEquals("/dang-nhap", hub("/dang-nhap/adh").getHeader("Location"));
        assertFalse(hub("/dang-nhap").getContentAsString(StandardCharsets.UTF_8).contains("/dang-nhap/adh"));
    }

    @Test
    void biểuMẫuTừTrangKhácBịTừChối() throws Exception {
        for (String url : new String[] {"/dang-nhap", "/dang-xuat", "/dong-bo"}) {
            for (String nguồn : new String[] {"https://la.vidu.vn", "null", "http://hub.vidu.vn"}) {
                var r = mvc.perform(post(java.net.URI.create("https://hub.vidu.vn:443" + url)).param("tk", "1").header("Origin", nguồn)).andReturn().getResponse();
                assertEquals(403, r.getStatus(), url + " " + nguồn);
            }
        }
        for (String nơi : new String[] {"hub.vidu.vn", "hub.1-2-3-4.vidu.io"}) {
            var r = mvc.perform(post(java.net.URI.create("https://" + nơi + ":443/dang-nhap")).param("ma", TOKEN).header("Origin", "https://" + nơi)).andReturn().getResponse();
            assertEquals(303, r.getStatus());
        }
    }
}
