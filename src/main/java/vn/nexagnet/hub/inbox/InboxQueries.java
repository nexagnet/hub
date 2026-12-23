package vn.nexagnet.hub.inbox;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Đọc hộp thư cho giao diện. Chỉ ĐỌC, không có đường nào sửa hay gửi tin. */
@Service
public class InboxQueries {

    public static final int CONVERSATIONS_PER_PAGE = 30;
    public static final int MESSAGES_PER_PAGE = 50;

    private final JdbcClient jdbc;

    public InboxQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record Account(long id, String platform, String name) {
    }

    /**
     * {@code contact} là tên nền tảng báo, thiếu thì tên trên đơn (adh), thiếu nữa thì là "Khách" kèm số thứ tự trong hub (không bao giờ là mã Zalo); {@code platformName} là
     * {@code contact} do nền tảng báo; {@code orderName} là tên trên đơn, có thể null.
     * {@code snippet} null là không còn tin nào; {@code lastFromShop} là tin cuối do shop gửi.
     */
    public record Conversation(long id, String platform, String account, String contact, boolean platformName, String orderName, boolean needsHuman,
                               Instant lastAt, String snippet, boolean lastFromShop) {

        public boolean named() {
            return platformName || orderName != null;
        }

        /** Tên đang hiện là tên trên đơn vì chưa biết tên nền tảng. */
        public boolean nameFromOrder() {
            return !platformName && orderName != null;
        }
    }

    public record Message(long id, String body, Instant sentAt, boolean fromShop) {
    }

    /** Một trang; {@code more} là còn trang cũ hơn. */
    public record Page<T>(List<T> items, boolean more) {

        static <T> Page<T> of(List<T> rows, int size) {
            return rows.size() > size ? new Page<>(rows.subList(0, size), true) : new Page<>(rows, false);
        }
    }

    private static final String CONVERSATION = """
            SELECT c.id, a.platform, a.display_name AS account, COALESCE(i.display_name, i.order_name, 'Khách ' || i.id) AS contact,
                   i.display_name IS NOT NULL AS platform_name, i.order_name,
                   c.needs_human, c.last_message_at, l.snippet, COALESCE(l.from_shop, false) AS from_shop
            FROM conversation c
            JOIN channel_account a ON a.id = c.account_id
            JOIN identity i ON i.id = c.identity_id
            LEFT JOIN LATERAL (SELECT left(m.body, 120) AS snippet, m.direction = 'out' AS from_shop FROM message m
                               WHERE m.conversation_id = c.id ORDER BY m.sent_at DESC, m.id DESC LIMIT 1) l ON true
            """;

    public List<Account> accounts() {
        return jdbc.sql("SELECT id, platform, display_name FROM channel_account ORDER BY id")
                .query((rs, n) -> new Account(rs.getLong(1), rs.getString(2), rs.getString(3)))
                .list();
    }

    /** Cuộc trò chuyện mới nhất trước; {@code accountId} null là mọi tài khoản, {@code customerWrote} là chỉ cuộc có tin khách gửi, {@code page} từ 1. */
    public Page<Conversation> conversations(Long accountId, boolean customerWrote, int page) {
        return Page.of(jdbc.sql(CONVERSATION + """
                        WHERE (CAST(:acc AS bigint) IS NULL OR c.account_id = :acc)
                          AND (NOT :wrote OR EXISTS (SELECT 1 FROM message k WHERE k.conversation_id = c.id AND k.direction = 'in'))
                        ORDER BY c.last_message_at DESC NULLS LAST, c.id DESC
                        LIMIT :n OFFSET :skip
                        """)
                .param("acc", accountId)
                .param("wrote", customerWrote)
                .param("n", CONVERSATIONS_PER_PAGE + 1)
                .param("skip", (long) (Math.max(1, page) - 1) * CONVERSATIONS_PER_PAGE)
                .query(InboxQueries::conversation)
                .list(), CONVERSATIONS_PER_PAGE);
    }

    public Optional<Conversation> conversation(long id) {
        return jdbc.sql(CONVERSATION + "WHERE c.id = :id").param("id", id).query(InboxQueries::conversation).optional();
    }

    /** Tin mới nhất trước; {@code before} là mã tin: chỉ lấy tin cũ hơn tin đó (null là từ tin mới nhất). */
    public Page<Message> messages(long conversationId, Long before) {
        return Page.of(jdbc.sql("""
                        SELECT id, body, sent_at, direction = 'out' FROM message
                        WHERE conversation_id = :conv
                          AND (CAST(:before AS bigint) IS NULL OR (sent_at, id) < (
                               SELECT b.sent_at, b.id FROM message b WHERE b.id = :before AND b.conversation_id = :conv))
                        ORDER BY sent_at DESC, id DESC LIMIT :n
                        """)
                .param("conv", conversationId)
                .param("before", before)
                .param("n", MESSAGES_PER_PAGE + 1)
                .query((rs, n) -> new Message(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(), rs.getBoolean(4)))
                .list(), MESSAGES_PER_PAGE);
    }

    private static Conversation conversation(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        var last = rs.getTimestamp("last_message_at");
        return new Conversation(rs.getLong("id"), rs.getString("platform"), rs.getString("account"), rs.getString("contact"),
                rs.getBoolean("platform_name"), rs.getString("order_name"), rs.getBoolean("needs_human"), last == null ? null : last.toInstant(),
                rs.getString("snippet"), rs.getBoolean("from_shop"));
    }
}
