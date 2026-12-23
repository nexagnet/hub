package vn.nexagnet.hub.inbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

class InboxRetentionTest {

    private JdbcClient jdbc;

    @BeforeEach
    void chuẩnBị() throws Exception {
        jdbc = TestDb.clean();
        jdbc.sql("INSERT INTO channel_account (workspace_id, platform, external_key, display_name) VALUES (1,'zalo','zalo-1','Zalo 1')").update();
        jdbc.sql("INSERT INTO identity (workspace_id, account_id, external_id) VALUES (1,1,'u1')").update();
        jdbc.sql("INSERT INTO conversation (workspace_id, account_id, identity_id) VALUES (1,1,1)").update();
        jdbc.sql("""
                INSERT INTO message (workspace_id, conversation_id, account_id, direction, kind, sender_kind, external_msg_id, body, sent_at)
                SELECT 1, 1, 1, 'in', 'text', 'customer', 'm' || d, 'x', now() - make_interval(days => d) FROM unnest(ARRAY[1, 89, 91, 400]) d
                """).update();
        jdbc.sql("INSERT INTO message (workspace_id, conversation_id, account_id, direction, kind, sender_kind, external_msg_id, body, sent_at)"
                + " SELECT 1, 1, 1, 'in', 'text', 'customer', 'cũ' || g, 'x', now() - interval '200 days' FROM generate_series(1, 1500) g").update();
    }

    @Test
    void chỉXóaTinQuáHạnKhôngXóaKhách() {
        assertEquals(1502, new InboxRetention(jdbc, 90).purge());
        assertEquals(List.of("m1", "m89"), jdbc.sql("SELECT external_msg_id FROM message ORDER BY id").query(String.class).list());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM identity").query(Integer.class).single());
        assertEquals(1, jdbc.sql("SELECT count(*) FROM conversation").query(Integer.class).single());
    }

    @Test
    void sốKhôngLàKhôngXóaVàHạnQuáNgắnBịTừChối() {
        assertEquals(0, new InboxRetention(jdbc, 0).purge());
        assertThrows(IllegalArgumentException.class, () -> new InboxRetention(jdbc, 3));
        assertThrows(IllegalArgumentException.class, () -> new InboxRetention(jdbc, -1));
    }
}
