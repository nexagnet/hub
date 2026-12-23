package vn.nexagnet.hub.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import vn.nexagnet.hub.inbox.CustomerMessaged;

class PhoneAlertTest {

    private static final String KÊNH = "https://ntfy.sh/kenh-gia-chi-de-thu-01";

    private Instant now = Instant.parse("2026-12-23T03:00:00Z");
    private boolean hỏng;
    private final List<String> đãGửi = new ArrayList<>();
    private int sốLầnGọi;
    private Runnable lúcGửi = () -> { };

    private final PhoneAlert báo = tạo("https://hub.vidu.vn/");

    private PhoneAlert tạo(String địaChỉ) {
        var ntfy = new Ntfy(JsonMapper.builder().build(), KÊNH) {
            @Override
            boolean send(String title, String message, String click) {
                sốLầnGọi++;
                lúcGửi.run();
                if (hỏng) {
                    return false;
                }
                đãGửi.add(title + "|" + message + "|" + click);
                return true;
            }
        };
        return new PhoneAlert(ntfy, địaChỉ, new Clock() {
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
    }

    private void kháchNhắn(long id) {
        báo.on(new CustomerMessaged(id, "zalo", "Zalo 1"));
    }

    private void sau(int giây) {
        now = now.plusSeconds(giây);
        báo.send();
    }

    @Test
    void báoNgayVàMởĐúngCuộcTròChuyện() {
        kháchNhắn(12);
        sau(0);
        assertEquals(List.of("Có tin nhắn Zalo mới|Zalo 1. Ấn để mở cuộc trò chuyện.|https://hub.vidu.vn/hop-thu/12"), đãGửi);
        sau(600);
        assertEquals(1, đãGửi.size());
    }

    @Test
    void nhắnLiênTiếpThìGộpNhưngKhôngBỏTinSau() {
        kháchNhắn(1);
        sau(0);
        kháchNhắn(1);
        kháchNhắn(1);
        sau(60);
        assertEquals(1, đãGửi.size());
        kháchNhắn(2);
        sau(2);
        assertEquals(2, đãGửi.size(), "cuộc khác không phải chờ");
        sau(58);
        assertEquals(3, đãGửi.size());
        sau(600);
        assertEquals(3, đãGửi.size());
    }

    @Test
    void tinTớiĐúngLúcĐangGửiVẫnĐượcBáo() {
        kháchNhắn(1);
        lúcGửi = () -> kháchNhắn(1);
        sau(0);
        lúcGửi = () -> { };
        sau(120);
        assertEquals(2, đãGửi.size());
    }

    @Test
    void nhiềuCuộcCùngLúcThìMộtThôngBáo() {
        for (int i = 1; i <= 4; i++) {
            kháchNhắn(i);
        }
        sau(0);
        assertEquals(List.of("Có tin nhắn mới|4 cuộc trò chuyện có khách nhắn. Ấn để mở hộp thư.|https://hub.vidu.vn/hop-thu?khach=true"), đãGửi);
        sau(600);
        assertEquals(1, đãGửi.size());
    }

    @Test
    void ntfyHỏngThìThửLạiThưaDầnVàKhôngMất() {
        hỏng = true;
        kháchNhắn(1);
        kháchNhắn(2);
        sau(0);
        assertEquals(1, sốLầnGọi, "hỏng thì dừng, không gọi tiếp cho cuộc sau");
        sau(29);
        assertEquals(1, sốLầnGọi);
        sau(1);
        assertEquals(2, sốLầnGọi);
        sau(59);
        assertEquals(2, sốLầnGọi);
        for (int i = 0; i < 40; i++) {
            sau(900);
        }
        assertEquals(42, sốLầnGọi, "không bao giờ chờ quá 15 phút");
        hỏng = false;
        sau(900);
        assertEquals(2, đãGửi.size());
    }

    @Test
    void cấuHìnhSaiThìTắtChứKhôngLàmHỏngHộpThư() {
        for (String url : new String[] {"", " ", "http://ntfy.sh/kenh-gia-chi-de-thu-01", "https://ntfy.sh/", "https://ntfy.sh/ngan",
                "https://ntfy.sh/kenh-gia-chi-de-thu-01/json", "kenh-gia-chi-de-thu-01", "https://ntfy.sh/kenh gia chi de thu"}) {
            assertFalse(new Ntfy(JsonMapper.builder().build(), url).enabled(), url);
        }
        assertTrue(new Ntfy(JsonMapper.builder().build(), KÊNH).enabled());
        var thiếuĐịaChỉ = tạo("");
        thiếuĐịaChỉ.on(new CustomerMessaged(1, "zalo", "Zalo 1"));
        thiếuĐịaChỉ.send();
        assertEquals(0, sốLầnGọi);
    }
}
