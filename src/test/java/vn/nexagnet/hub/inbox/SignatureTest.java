package vn.nexagnet.hub.inbox;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class SignatureTest {

    private static final byte[] BODY = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);

    @Test
    void chữKýĐúngThìHợpLệ() {
        String sig = Signature.sign("bí-mật", "1000", BODY);
        assertTrue(Signature.valid("bí-mật", "1000", sig, BODY, 1000));
        assertTrue(Signature.valid("bí-mật", "1000", sig.toUpperCase(), BODY, 1100));
    }

    @Test
    void saiBíMậtHoặcSửaThânThìKhôngHợpLệ() {
        String sig = Signature.sign("bí-mật", "1000", BODY);
        assertFalse(Signature.valid("khác", "1000", sig, BODY, 1000));
        assertFalse(Signature.valid("bí-mật", "1000", sig, "{\"a\":2}".getBytes(StandardCharsets.UTF_8), 1000));
        assertFalse(Signature.valid("bí-mật", "1001", sig, BODY, 1000));
    }

    @Test
    void thờiĐiểmLệchQuáNămPhútThìKhôngHợpLệ() {
        String sig = Signature.sign("s", "1000", BODY);
        assertTrue(Signature.valid("s", "1000", sig, BODY, 1000 + Signature.MAX_SKEW_SECONDS));
        assertFalse(Signature.valid("s", "1000", sig, BODY, 1000 + Signature.MAX_SKEW_SECONDS + 1));
        assertFalse(Signature.valid("s", "1000", sig, BODY, 1000 - Signature.MAX_SKEW_SECONDS - 1));
    }

    @Test
    void thiếuHoặcSaiĐịnhDạngThìKhôngHợpLệ() {
        String sig = Signature.sign("s", "1000", BODY);
        assertFalse(Signature.valid("", "1000", sig, BODY, 1000));
        assertFalse(Signature.valid(null, "1000", sig, BODY, 1000));
        assertFalse(Signature.valid("s", null, sig, BODY, 1000));
        assertFalse(Signature.valid("s", "abc", sig, BODY, 1000));
        assertFalse(Signature.valid("s", "1000", null, BODY, 1000));
    }

    @Test
    void mãQuảnTrịSoSánhĐúng() {
        assertTrue(Signature.sameToken("abc", "abc"));
        assertFalse(Signature.sameToken("abc", "abd"));
        assertFalse(Signature.sameToken("", ""));
        assertFalse(Signature.sameToken("abc", null));
    }
}
