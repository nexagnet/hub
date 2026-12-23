package vn.nexagnet.hub.inbox;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lưu tin bộ nối đẩy về. Tất cả trong một giao dịch: lỗi ghi thì không lưu gì và bộ nối phải gửi lại.
 * Chống trùng theo (tài khoản, mã ngoài). Chỉ nhận tin chữ, hai chiều: khách gửi, và
 * tin chính tài khoản shop gửi đi (người dùng duyệt 23/12/2026).
 * Không ghi nội dung tin hay tên người vào log.
 */
@Service
public class IngestService {

    static final int MAX_MESSAGES = 200;
    static final int MAX_TEXT = 20_000;
    static final int MAX_ID = 200;
    /** Bộ nối giữ tin chờ tới 7 ngày khi hub tắt; tin cũ hơn mức này không còn là tin mới để báo. */
    static final Duration NEWS = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    public IngestService(JdbcClient jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    private record Account(long id, long workspaceId, String platform, String name) {
    }

    /** Tài khoản không có hoặc đã tắt. */
    public static final class UnknownAccountException extends RuntimeException {
        public UnknownAccountException() {
            super("unknown-account");
        }
    }

    /** Yêu cầu sai khuôn. */
    public static final class BadRequestException extends RuntimeException {
        public BadRequestException(String message) {
            super(message);
        }
    }

    @Transactional
    public IngestResult ingest(IngestRequest req) {
        if (req == null || req.account() == null || req.messages() == null) {
            throw new BadRequestException("thiếu account hoặc messages");
        }
        if (req.messages().size() > MAX_MESSAGES) {
            throw new BadRequestException("quá " + MAX_MESSAGES + " tin mỗi lần");
        }
        var account = jdbc.sql("""
                        SELECT id, workspace_id, platform, display_name FROM channel_account
                        WHERE platform = :platform AND external_key = :key AND active
                        ORDER BY id LIMIT 1
                        """)
                .param("platform", String.valueOf(req.account().platform()))
                .param("key", String.valueOf(req.account().key()))
                .query((rs, n) -> new Account(rs.getLong("id"), rs.getLong("workspace_id"), rs.getString("platform"), rs.getString("display_name")))
                .optional()
                .orElseThrow(UnknownAccountException::new);
        long accountId = account.id();
        long workspaceId = account.workspaceId();

        int stored = 0;
        int duplicates = 0;
        int skipped = 0;
        var wrote = new LinkedHashSet<Long>();
        Instant newsFrom = Instant.now().minus(NEWS);
        for (IngestRequest.Msg m : req.messages()) {
            Parsed p = parse(m);
            if (p == null) {
                skipped++;
                continue;
            }
            long identityId = jdbc.sql("""
                            INSERT INTO identity (workspace_id, account_id, external_id, display_name)
                            VALUES (:ws, :acc, :ext, :name)
                            ON CONFLICT (account_id, external_id)
                            DO UPDATE SET display_name = COALESCE(EXCLUDED.display_name, identity.display_name)
                            RETURNING id
                            """)
                    .param("ws", workspaceId)
                    .param("acc", accountId)
                    .param("ext", p.senderId)
                    .param("name", p.senderName)
                    .query(Long.class)
                    .single();
            long conversationId = jdbc.sql("""
                            INSERT INTO conversation (workspace_id, account_id, identity_id)
                            VALUES (:ws, :acc, :ident)
                            ON CONFLICT (account_id, identity_id) DO UPDATE SET identity_id = EXCLUDED.identity_id
                            RETURNING id
                            """)
                    .param("ws", workspaceId)
                    .param("acc", accountId)
                    .param("ident", identityId)
                    .query(Long.class)
                    .single();
            List<Long> inserted = jdbc.sql("""
                            INSERT INTO message (workspace_id, conversation_id, account_id, direction, kind, sender_kind,
                                                 external_msg_id, body, sent_at, bridge_seq)
                            VALUES (:ws, :conv, :acc, :dir, 'text', :who, :ext, :body, :sent, :seq)
                            ON CONFLICT (account_id, external_msg_id) DO NOTHING
                            RETURNING id
                            """)
                    .param("ws", workspaceId)
                    .param("conv", conversationId)
                    .param("acc", accountId)
                    .param("dir", p.out ? "out" : "in")
                    .param("who", p.out ? "shop" : "customer")
                    .param("ext", p.externalId)
                    .param("body", p.text)
                    .param("sent", java.sql.Timestamp.from(p.sentAt))
                    .param("seq", req.seq())
                    .query(Long.class)
                    .list();
            if (inserted.isEmpty()) {
                duplicates++;
                continue;
            }
            stored++;
            if (!p.out && !req.isHistory() && p.sentAt.isAfter(newsFrom)) {
                wrote.add(conversationId);
            }
            jdbc.sql("""
                            UPDATE conversation
                            SET last_message_at = GREATEST(COALESCE(last_message_at, :sent), :sent)
                            WHERE id = :conv
                            """)
                    .param("sent", java.sql.Timestamp.from(p.sentAt))
                    .param("conv", conversationId)
                    .update();
            // Payload chỉ có mã số, không có nội dung tin hay tên.
            jdbc.sql("""
                            INSERT INTO event (workspace_id, type, payload)
                            VALUES (:ws, :type, jsonb_build_object(
                                    'messageId', CAST(:mid AS bigint),
                                    'conversationId', CAST(:conv AS bigint),
                                    'accountId', CAST(:acc AS bigint)))
                            """)
                    .param("ws", workspaceId)
                    .param("type", req.isHistory() ? "message.imported" : p.out ? "message.sent" : "message.received")
                    .param("mid", inserted.get(0))
                    .param("conv", conversationId)
                    .param("acc", accountId)
                    .update();
        }
        // Người nghe chạy sau khi giao dịch xong, nên không báo tin chưa lưu được.
        wrote.forEach(id -> events.publishEvent(new CustomerMessaged(id, account.platform(), account.name())));
        return new IngestResult(stored, duplicates, skipped);
    }

    /** {@code senderId} là mã của khách ở cả hai chiều. */
    private record Parsed(boolean out, String externalId, String senderId, String senderName, String text, Instant sentAt) {
    }

    /** Trả null nếu tin không được nhận ở bản này hoặc thiếu trường. */
    private static Parsed parse(IngestRequest.Msg m) {
        if (m == null || !"text".equals(m.kind())) {
            return null;
        }
        boolean out = "out".equals(m.direction());
        IngestRequest.Sender customer = out ? m.to() : m.from();
        if (customer == null || (!out && !"in".equals(m.direction()))) {
            return null;
        }
        String ext = trimToNull(m.externalId());
        String sender = trimToNull(customer.externalId());
        String text = m.text();
        if (ext == null || sender == null || text == null || text.isBlank()) {
            return null;
        }
        if (ext.length() > MAX_ID || sender.length() > MAX_ID || text.length() > MAX_TEXT) {
            return null;
        }
        Instant sent;
        try {
            sent = Instant.parse(m.sentAt());
        } catch (DateTimeParseException | NullPointerException e) {
            return null;
        }
        String name = trimToNull(customer.name());
        if (name != null && name.length() > MAX_ID) {
            name = name.substring(0, MAX_ID);
        }
        return new Parsed(out, ext, sender, name, text, sent);
    }

    private static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
