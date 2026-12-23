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

    @BeforeEach
    void chuẩnBị() throws Exception {
        jdbc = TestDb.clean();
        mvc = mvc(login);
    }

    private MockMvc mvc(WebLogin l) {
        return MockMvcBuilders.standaloneSetup(new InboxPages(new InboxQueries(jdbc), new PhoneSync(jdbc, "zalo-1"), l)).addFilters(new SecurityHeaders()).build();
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
        assertTrue(cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict") && cookie.contains("Secure"));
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
        assertTrue(mới.indexOf("số 71.") < mới.indexOf("số 120."));
        String giữa = trang("/hop-thu/1?truoc=71");
        assertTrue(giữa.contains("số 21.") && giữa.contains("số 70.") && !giữa.contains("số 71.") && !giữa.contains("số 20."));
        String đầu = trang("/hop-thu/1?truoc=21");
        assertTrue(đầu.contains("số 1.") && đầu.contains("số 20.") && !đầu.contains("Xem tin cũ hơn"));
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
        assertTrue(trang("/hop-thu").contains("Shop: alo"));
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
}
