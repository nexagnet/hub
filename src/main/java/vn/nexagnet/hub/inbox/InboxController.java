package vn.nexagnet.hub.inbox;

import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Xem hộp thư và khai báo tài khoản kênh. Chỉ dành cho quản trị: cần mã quản trị trong tiêu đề
 * Authorization (Bearer). Chưa đặt HUB_ADMIN_TOKEN thì tắt (503). Bản này chỉ ĐỌC tin, không gửi gì.
 */
@RestController
@RequestMapping("/api")
public class InboxController {

    private static final List<String> PLATFORMS = List.of("zalo", "telegram", "email");

    private final JdbcClient jdbc;
    private final String adminToken;

    public InboxController(JdbcClient jdbc, @Value("${hub.admin.token:}") String adminToken) {
        this.jdbc = jdbc;
        this.adminToken = adminToken;
    }

    public record NewAccount(String platform, String key, String displayName) {
    }

    @PostMapping("/admin/accounts")
    public ResponseEntity<?> createAccount(
            @RequestHeader(name = "Authorization", required = false) String auth, @RequestBody NewAccount req) {
        ResponseEntity<String> denied = check(auth);
        if (denied != null) {
            return denied;
        }
        if (req == null || req.platform() == null || !PLATFORMS.contains(req.platform())
                || req.key() == null || req.key().isBlank() || req.key().length() > 200
                || req.displayName() == null || req.displayName().isBlank() || req.displayName().length() > 200) {
            return ResponseEntity.badRequest().body("bad-account");
        }
        Long id = jdbc.sql("""
                        INSERT INTO channel_account (workspace_id, platform, external_key, display_name)
                        VALUES ((SELECT min(id) FROM workspace), :platform, :key, :name)
                        ON CONFLICT (workspace_id, platform, external_key) DO NOTHING
                        RETURNING id
                        """)
                .param("platform", req.platform())
                .param("key", req.key().trim())
                .param("name", req.displayName().trim())
                .query(Long.class)
                .optional()
                .orElse(null);
        if (id == null) {
            return ResponseEntity.status(409).body("exists");
        }
        return ResponseEntity.status(201).body(Map.of("id", id));
    }

    @GetMapping("/inbox/conversations")
    public ResponseEntity<?> conversations(
            @RequestHeader(name = "Authorization", required = false) String auth,
            @RequestParam(defaultValue = "50") int limit) {
        ResponseEntity<String> denied = check(auth);
        if (denied != null) {
            return denied;
        }
        int n = Math.max(1, Math.min(limit, 200));
        List<Map<String, Object>> rows = jdbc.sql("""
                        SELECT c.id, a.platform, a.display_name AS account, i.display_name AS contact,
                               c.needs_human, c.last_message_at,
                               left((SELECT m.body FROM message m WHERE m.conversation_id = c.id
                                     ORDER BY m.sent_at DESC, m.id DESC LIMIT 1), 80) AS snippet
                        FROM conversation c
                        JOIN channel_account a ON a.id = c.account_id
                        JOIN identity i ON i.id = c.identity_id
                        ORDER BY c.last_message_at DESC NULLS LAST, c.id DESC
                        LIMIT :n
                        """)
                .param("n", n)
                .query()
                .listOfRows();
        return ResponseEntity.ok(rows);
    }

    @GetMapping("/inbox/conversations/{id}/messages")
    public ResponseEntity<?> messages(
            @RequestHeader(name = "Authorization", required = false) String auth,
            @PathVariable long id,
            @RequestParam(defaultValue = "50") int limit) {
        ResponseEntity<String> denied = check(auth);
        if (denied != null) {
            return denied;
        }
        int n = Math.max(1, Math.min(limit, 200));
        List<Map<String, Object>> rows = jdbc.sql("""
                        SELECT id, direction, kind, sender_kind, body, sent_at
                        FROM message WHERE conversation_id = :id
                        ORDER BY sent_at DESC, id DESC LIMIT :n
                        """)
                .param("id", id)
                .param("n", n)
                .query()
                .listOfRows();
        return ResponseEntity.ok(rows);
    }

    private ResponseEntity<String> check(String auth) {
        if (adminToken.isBlank()) {
            return ResponseEntity.status(503).body("disabled");
        }
        String given = auth != null && auth.startsWith("Bearer ") ? auth.substring(7) : null;
        if (!Signature.sameToken(adminToken, given)) {
            return ResponseEntity.status(401).body("unauthorized");
        }
        return null;
    }
}
