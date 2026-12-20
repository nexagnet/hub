package vn.nexagnet.hub.inbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

class ControllersTest {

    private static final String SECRET = "bí-mật-thử";
    private static final String TOKEN = "mã-quản-trị-thử";

    private JdbcClient jdbc;
    private MockMvc ingest;
    private MockMvc ingestTắt;
    private MockMvc inbox;
    private MockMvc inboxTắt;

    @BeforeEach
    void chuẩnBị() throws Exception {
        jdbc = TestDb.clean();
        JsonMapper json = JsonMapper.builder().build();
        var service = new IngestService(jdbc);
        ingest = MockMvcBuilders.standaloneSetup(new IngestController(service, json, SECRET)).build();
        ingestTắt = MockMvcBuilders.standaloneSetup(new IngestController(service, json, "")).build();
        inbox = MockMvcBuilders.standaloneSetup(new InboxController(jdbc, TOKEN)).build();
        inboxTắt = MockMvcBuilders.standaloneSetup(new InboxController(jdbc, "")).build();
    }

    private static String ts() {
        return String.valueOf(Instant.now().getEpochSecond());
    }

    private int gửi(MockMvc mvc, String body, String secret, String timestamp) throws Exception {
        var req = post("/api/ingest/messages").contentType(MediaType.APPLICATION_JSON)
                .content(body.getBytes(StandardCharsets.UTF_8));
        if (timestamp != null) {
            req.header("X-Hub-Timestamp", timestamp);
        }
        if (secret != null) {
            req.header("X-Hub-Signature", Signature.sign(secret, timestamp, body.getBytes(StandardCharsets.UTF_8)));
        }
        return mvc.perform(req).andReturn().getResponse().getStatus();
    }

    private static final String BODY = """
            {"account":{"platform":"zalo","key":"acc-1"},"seq":3,"messages":[
              {"externalId":"m1","from":{"externalId":"u1","name":"An"},"direction":"in","kind":"text",
               "text":"Chào shop","sentAt":"2026-12-20T10:00:00Z"}]}
            """;

    private void tạoTàiKhoản() {
        jdbc.sql("INSERT INTO channel_account (workspace_id, platform, external_key, display_name)"
                        + " VALUES (1, 'zalo', 'acc-1', 'Tài khoản 1')")
                .update();
    }

    @Test
    void ingestChưaĐặtBíMậtThìTắt503() throws Exception {
        assertEquals(503, gửi(ingestTắt, BODY, SECRET, ts()));
    }

    @Test
    void ingestKhôngChữKýHoặcSaiChữKýLà401() throws Exception {
        assertEquals(401, gửi(ingest, BODY, null, ts()));
        assertEquals(401, gửi(ingest, BODY, "sai-bí-mật", ts()));
        assertEquals(401, gửi(ingest, BODY, SECRET, String.valueOf(Instant.now().getEpochSecond() - 3600)));
    }

    @Test
    void ingestThânQuáLớnLà413() throws Exception {
        String lớn = "{\"x\":\"" + "a".repeat(IngestController.MAX_BODY_BYTES) + "\"}";
        assertEquals(413, gửi(ingest, lớn, SECRET, ts()));
    }

    @Test
    void ingestJsonHỏngLà400() throws Exception {
        assertEquals(400, gửi(ingest, "{không phải json", SECRET, ts()));
    }

    @Test
    void ingestTàiKhoảnLạLà404() throws Exception {
        assertEquals(404, gửi(ingest, BODY, SECRET, ts()));
    }

    @Test
    void ingestĐúngLưuTinVàGửiLạiKhôngTrùng() throws Exception {
        tạoTàiKhoản();
        assertEquals(200, gửi(ingest, BODY, SECRET, ts()));
        assertEquals(200, gửi(ingest, BODY, SECRET, ts()));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM message").query(Integer.class).single());
    }

    @Test
    void xemHộpThưCầnMãQuảnTrị() throws Exception {
        assertEquals(503, inboxTắt.perform(get("/api/inbox/conversations")).andReturn().getResponse().getStatus());
        assertEquals(401, inbox.perform(get("/api/inbox/conversations")).andReturn().getResponse().getStatus());
        assertEquals(401, inbox.perform(get("/api/inbox/conversations").header("Authorization", "Bearer sai"))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void khaiBáoTàiKhoảnVàXemCuộcTròChuyện() throws Exception {
        var tạo = post("/api/admin/accounts").header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"platform\":\"zalo\",\"key\":\"acc-1\",\"displayName\":\"Tài khoản 1\"}");
        assertEquals(201, inbox.perform(tạo).andReturn().getResponse().getStatus());
        assertEquals(409, inbox.perform(tạo).andReturn().getResponse().getStatus());
        var sai = post("/api/admin/accounts").header("Authorization", "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"platform\":\"fax\",\"key\":\"x\",\"displayName\":\"y\"}");
        assertEquals(400, inbox.perform(sai).andReturn().getResponse().getStatus());

        assertEquals(200, gửi(ingest, BODY, SECRET, ts()));
        String ds = inbox.perform(get("/api/inbox/conversations").header("Authorization", "Bearer " + TOKEN))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(ds.contains("Chào shop"), ds);
        long id = jdbc.sql("SELECT id FROM conversation").query(Long.class).single();
        String tin = inbox.perform(get("/api/inbox/conversations/" + id + "/messages")
                        .header("Authorization", "Bearer " + TOKEN))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(tin.contains("Chào shop"), tin);
    }
}
