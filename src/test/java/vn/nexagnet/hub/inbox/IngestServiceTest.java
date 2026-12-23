package vn.nexagnet.hub.inbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class IngestServiceTest {

    private JdbcClient jdbc;
    private IngestService service;
    private final List<Object> báo = new java.util.ArrayList<>();

    @BeforeEach
    void chuẩnBị() throws Exception {
        jdbc = TestDb.clean();
        service = new IngestService(jdbc, báo::add);
        jdbc.sql("INSERT INTO channel_account (workspace_id, platform, external_key, display_name)"
                        + " VALUES (1, 'zalo', 'acc-1', 'Tài khoản 1')")
                .update();
    }

    private static IngestRequest.Msg tin(String id, String from, String text) {
        return new IngestRequest.Msg(id, new IngestRequest.Sender(from, "Khách " + from), null, "in", "text", text,
                "2026-12-20T10:00:00Z");
    }

    private IngestRequest yêuCầu(IngestRequest.Msg... msgs) {
        return new IngestRequest(new IngestRequest.Account("zalo", "acc-1"), 7L, List.of(msgs), null);
    }

    private int đếm(String bảng) {
        return jdbc.sql("SELECT count(*) FROM " + bảng).query(Integer.class).single();
    }

    @Test
    void lưuTinMớiTạoDanhTínhCuộcTròChuyệnVàSựKiện() {
        IngestResult r = service.ingest(yêuCầu(tin("m1", "u1", "Chào shop"), tin("m2", "u1", "Còn hàng không")));
        assertEquals(new IngestResult(2, 0, 0), r);
        assertEquals(2, đếm("message"));
        assertEquals(1, đếm("identity"));
        assertEquals(1, đếm("conversation"));
        assertEquals(2, đếm("event"));
        assertEquals(7L, jdbc.sql("SELECT max(bridge_seq) FROM message").query(Long.class).single());
    }

    @Test
    void gửiLạiCùngTinThìKhôngLưuTrùngVàKhôngThêmSựKiện() {
        service.ingest(yêuCầu(tin("m1", "u1", "Chào")));
        IngestResult again = service.ingest(yêuCầu(tin("m1", "u1", "Chào")));
        assertEquals(new IngestResult(0, 1, 0), again);
        assertEquals(1, đếm("message"));
        assertEquals(1, đếm("event"));
    }

    @Test
    void cùngMãNgoàiỞHaiTàiKhoảnKhácNhauLàHaiTin() {
        jdbc.sql("INSERT INTO channel_account (workspace_id, platform, external_key, display_name)"
                        + " VALUES (1, 'zalo', 'acc-2', 'Tài khoản 2')")
                .update();
        service.ingest(yêuCầu(tin("m1", "u1", "Chào")));
        service.ingest(new IngestRequest(new IngestRequest.Account("zalo", "acc-2"), 1L, List.of(tin("m1", "u1", "Chào")), null));
        assertEquals(2, đếm("message"));
        assertEquals(2, đếm("identity"));
    }

    @Test
    void tinShopGửiTrựcTiếpVàoĐúngCuộcTròChuyệnVàGhiSựKiệnRiêng() {
        service.ingest(yêuCầu(tin("m1", "u1", "còn không")));
        var ra = new IngestRequest.Msg("m2", null, new IngestRequest.Sender("u1", null), "out", "text", "dạ còn ạ", "2026-12-20T10:05:00Z");
        assertEquals(new IngestResult(1, 0, 0), service.ingest(yêuCầu(ra)));
        assertEquals(new IngestResult(0, 1, 0), service.ingest(yêuCầu(ra)));
        assertEquals(1, đếm("conversation"));
        assertEquals(1, đếm("message WHERE direction = 'out' AND sender_kind = 'shop'"));
        assertEquals(1, đếm("event WHERE type = 'message.sent'"));
        assertEquals(1, đếm("event WHERE type = 'message.received'"));
    }

    @Test
    void chỉNhậnTinChữ_LoạiChưaDuyệtHoặcThiếuKháchBịBỏQua() {
        var ra = new IngestRequest.Msg("m1", new IngestRequest.Sender("u1", "A"), null, "out", "text", "thiếu người nhận",
                "2026-12-20T10:00:00Z");
        var ảnh = new IngestRequest.Msg("m2", new IngestRequest.Sender("u1", "A"), null, "in", "image", "x",
                "2026-12-20T10:00:00Z");
        IngestResult r = service.ingest(yêuCầu(ra, ảnh, tin("m3", "u1", "Chữ")));
        assertEquals(new IngestResult(1, 0, 2), r);
        assertEquals(1, đếm("message"));
    }

    @Test
    void tinThiếuTrườngHoặcSaiGiờBịBỏQua() {
        var rỗng = tin("m1", "u1", "   ");
        var thiếuMã = tin(" ", "u1", "Chữ");
        var saiGiờ = new IngestRequest.Msg("m3", new IngestRequest.Sender("u1", "A"), null, "in", "text", "Chữ", "hôm qua");
        var quáDài = tin("m4", "u1", "x".repeat(IngestService.MAX_TEXT + 1));
        IngestResult r = service.ingest(yêuCầu(rỗng, thiếuMã, saiGiờ, quáDài));
        assertEquals(new IngestResult(0, 0, 4), r);
        assertEquals(0, đếm("message"));
    }

    @Test
    void tàiKhoảnLạHoặcĐãTắtBịTừChối() {
        var lạ = new IngestRequest(new IngestRequest.Account("zalo", "không-có"), 1L, List.of(tin("m1", "u1", "x")), null);
        assertThrows(IngestService.UnknownAccountException.class, () -> service.ingest(lạ));
        jdbc.sql("UPDATE channel_account SET active = false").update();
        assertThrows(IngestService.UnknownAccountException.class, () -> service.ingest(yêuCầu(tin("m1", "u1", "x"))));
    }

    @Test
    void quáNhiềuTinMỗiLầnBịTừChối() {
        var nhiều = new java.util.ArrayList<IngestRequest.Msg>();
        for (int i = 0; i <= IngestService.MAX_MESSAGES; i++) {
            nhiều.add(tin("m" + i, "u1", "x"));
        }
        var req = new IngestRequest(new IngestRequest.Account("zalo", "acc-1"), 1L, nhiều, null);
        assertThrows(IngestService.BadRequestException.class, () -> service.ingest(req));
        assertEquals(0, đếm("message"));
    }

    @Test
    void sựKiệnKhôngChứaNộiDungTinHayTên() {
        service.ingest(yêuCầu(tin("m1", "u-bí-mật", "Số của tôi là 0900")));
        String payload = jdbc.sql("SELECT payload::text FROM event").query(String.class).single();
        assertEquals(false, payload.contains("0900"));
        assertEquals(false, payload.contains("Khách"));
        assertEquals(false, payload.contains("u-bí-mật"));
    }

    @Test
    void thờiĐiểmTinMớiNhấtLàLastMessageAt() {
        var cũ = new IngestRequest.Msg("m1", new IngestRequest.Sender("u1", "A"), null, "in", "text", "cũ",
                "2026-12-19T10:00:00Z");
        var mới = new IngestRequest.Msg("m2", new IngestRequest.Sender("u1", "A"), null, "in", "text", "mới",
                "2026-12-20T10:00:00Z");
        service.ingest(yêuCầu(mới));
        service.ingest(yêuCầu(cũ));
        String t = jdbc.sql("SELECT to_char(last_message_at AT TIME ZONE 'UTC', 'YYYY-MM-DD') FROM conversation")
                .query(String.class)
                .single();
        assertEquals("2026-12-20", t);
    }

    @Test
    void tinCũTừĐiệnThoạiLấyHaiChiềuVàGhiSựKiệnRiêng() {
        var khách = new IngestRequest.Sender("u1", null);
        var ra = new IngestRequest.Msg("m1", null, khách, "out", "text", "dạ còn ạ", "2026-12-01T10:00:00Z");
        var thiếuKhách = new IngestRequest.Msg("m2", khách, null, "out", "text", "x", "2026-12-01T10:00:00Z");
        var req = new IngestRequest(new IngestRequest.Account("zalo", "acc-1"), null, List.of(ra, thiếuKhách, tin("m3", "u1", "còn không")), true);
        assertEquals(new IngestResult(2, 0, 1), service.ingest(req));
        assertEquals(new IngestResult(0, 2, 1), service.ingest(req));
        assertEquals(1, đếm("conversation"));
        assertEquals(1, đếm("message WHERE direction = 'out' AND sender_kind = 'shop'"));
        assertEquals(2, đếm("event WHERE type = 'message.imported'"));
    }

    private static IngestRequest.Msg tinLúc(String id, String from, Instant lúc) {
        return new IngestRequest.Msg(id, new IngestRequest.Sender(from, "Khách"), null, "in", "text", "chào", lúc.toString());
    }

    @Test
    void chỉBáoTinKháchVừaNhắn_MỗiCuộcMộtLần() {
        Instant giờ = Instant.now();
        service.ingest(yêuCầu(tinLúc("m1", "u1", giờ), tinLúc("m2", "u1", giờ), tinLúc("m3", "u2", giờ)));
        var ids = jdbc.sql("SELECT id FROM conversation ORDER BY id").query(Long.class).list();
        assertEquals(List.of(new CustomerMessaged(ids.get(0), "zalo", "Tài khoản 1"), new CustomerMessaged(ids.get(1), "zalo", "Tài khoản 1")), báo);

        báo.clear();
        service.ingest(yêuCầu(tinLúc("m1", "u1", giờ)));
        service.ingest(yêuCầu(tinLúc("m4", "u1", giờ.minus(IngestService.NEWS).minusSeconds(60))));
        service.ingest(yêuCầu(new IngestRequest.Msg("m5", null, new IngestRequest.Sender("u1", null), "out", "text", "dạ", giờ.toString())));
        service.ingest(new IngestRequest(new IngestRequest.Account("zalo", "acc-1"), null, List.of(tinLúc("m6", "u1", giờ)), true));
        assertEquals(List.of(), báo, "tin trùng, tin quá cũ, tin shop gửi, tin cũ chép lại");
    }
}
