package vn.nexagnet.hub.inbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Chạy cả ứng dụng với một ntfy giả: tin lưu xong mới báo, và thứ gửi ra ngoài không có gì của khách. */
@SpringBootTest
class PhoneAlertWiringTest {

    private static final BlockingQueue<String> NHẬN = new LinkedBlockingQueue<>();
    private static HttpServer ntfy;

    @TestConfiguration
    static class CơSởDữLiệu {
        @Bean
        DataSource dataSource() throws Exception {
            return TestDb.dataSource();
        }
    }

    @DynamicPropertySource
    static void cấuHình(DynamicPropertyRegistry r) throws Exception {
        ntfy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ntfy.createContext("/", x -> {
            NHẬN.add(x.getRequestURI() + " " + new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            x.sendResponseHeaders(200, -1);
            x.close();
        });
        ntfy.start();
        r.add("hub.notify.ntfy-url", () -> "http://127.0.0.1:" + ntfy.getAddress().getPort() + "/kenh-gia-chi-de-thu-01");
        r.add("hub.notify.public-url", () -> "https://hub.vidu.vn");
        r.add("spring.flyway.enabled", () -> "false");
    }

    @AfterAll
    static void tắt() {
        ntfy.stop(0);
    }

    @Autowired
    private IngestService service;
    @Autowired
    private TransactionTemplate giaoDịch;

    private static IngestRequest tin(String id) {
        var m = new IngestRequest.Msg(id, new IngestRequest.Sender("999000111", "Khách Bí Mật"), null, "in", "text", "gọi em 0900000000", Instant.now().toString());
        return new IngestRequest(new IngestRequest.Account("zalo", "acc-1"), 1L, List.of(m), null);
    }

    @Test
    void lưuXongMớiBáoVàKhôngLộGìCủaKhách() throws Exception {
        var jdbc = TestDb.clean();
        jdbc.sql("INSERT INTO channel_account (workspace_id, platform, external_key, display_name) VALUES (1, 'zalo', 'acc-1', 'Zalo 1')").update();
        giaoDịch.executeWithoutResult(t -> {
            service.ingest(tin("m0"));
            t.setRollbackOnly();
        });
        assertNull(NHẬN.poll(4, TimeUnit.SECONDS), "giao dịch hỏng thì không báo");

        service.ingest(tin("m1"));
        String gửi = NHẬN.poll(10, TimeUnit.SECONDS);
        long id = jdbc.sql("SELECT id FROM conversation").query(Long.class).single();
        assertEquals("/", gửi.substring(0, gửi.indexOf(' ')));
        JsonNode j = JsonMapper.builder().build().readTree(gửi.substring(gửi.indexOf(' ') + 1));
        assertEquals("kenh-gia-chi-de-thu-01", j.get("topic").asString());
        assertEquals("Có tin nhắn Zalo mới", j.get("title").asString());
        assertEquals("https://hub.vidu.vn/hop-thu/" + id, j.get("click").asString());
        for (String kín : new String[] {"Bí Mật", "0900000000", "999000111", "gọi em"}) {
            assertFalse(gửi.contains(kín), kín);
        }
    }
}
