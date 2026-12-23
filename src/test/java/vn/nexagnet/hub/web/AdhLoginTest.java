package vn.nexagnet.hub.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AdhLoginTest {

    /** Cùng giá trị với test bên adh (HubLoginTest): đổi cách ký ở một bên là test đỏ. */
    @Test
    void chuỗiKýKhớpVớiAdh() {
        assertEquals("31ddf2763d54d81455d656817da2952f974c9e1628aa2076140d4d7b32395c62",
                AdhLogin.sign("khoa-gia-chi-de-thu-0123456789abcdef", "https://hub.vidu.vn", "1800000000", "ab".repeat(32)));
    }
}
