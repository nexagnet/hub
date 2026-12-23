package vn.nexagnet.hub.inbox;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Việc "Đồng bộ tin cũ từ điện thoại". Hub chỉ ghi yêu cầu và tiến độ; bộ nối tự đến nhận việc (hub không gọi vào bộ nối).
 * Mỗi tài khoản một việc đang chạy, hai lần bấm cách nhau tối thiểu {@value #GAP_MINUTES} phút, không bao giờ tự chạy lại.
 */
@Service
public class PhoneSync {

    static final int DAYS = 90;
    static final int GAP_MINUTES = 10;
    /** Bộ nối im lặng quá lâu (tắt máy, mất mạng) thì coi như hỏng để người dùng bấm lại được. */
    static final int STALE_MINUTES = 20;
    private static final Set<String> REPORTED = Set.of("waiting_phone", "receiving", "done", "failed");

    private final JdbcClient jdbc;
    private final Set<String> enabledKeys;

    /** {@code accounts}: tên các tài khoản được bật, cách nhau bằng dấu phẩy (ví dụ zalo-2); trống là tắt hết. */
    public PhoneSync(JdbcClient jdbc, @Value("${hub.phone-sync.accounts:}") String accounts) {
        this.jdbc = jdbc;
        this.enabledKeys = Set.of(accounts.trim().split("\\s*,\\s*"));
    }

    public record Account(long id, String name) {
    }

    /** Các tài khoản Zalo được bật đồng bộ. */
    public List<Account> accounts() {
        return jdbc.sql("SELECT id, display_name FROM channel_account WHERE platform = 'zalo' AND active AND external_key IN (:keys) ORDER BY id")
                .param("keys", enabledKeys)
                .query((rs, n) -> new Account(rs.getLong(1), rs.getString(2)))
                .list();
    }

    public record Run(String status, int received, Integer chats, String error, Instant updatedAt) {

        public boolean active() {
            return !"done".equals(status) && !"failed".equals(status);
        }
    }

    record Job(long id, int days) {
    }

    /** Ghi yêu cầu mới; false khi tài khoản không được bật đồng bộ, đang có việc chạy hoặc vừa bấm xong. */
    @Transactional
    public boolean request(long accountId) {
        expire(accountId);
        return jdbc.sql("""
                        INSERT INTO phone_sync (workspace_id, account_id)
                        SELECT a.workspace_id, a.id FROM channel_account a
                        WHERE a.id = :acc AND a.platform = 'zalo' AND a.active AND a.external_key IN (:keys)
                          AND NOT EXISTS (SELECT 1 FROM phone_sync s WHERE s.account_id = a.id
                                          AND s.created_at > now() - make_interval(mins => :gap))
                        ON CONFLICT (account_id) WHERE status NOT IN ('done', 'failed') DO NOTHING
                        """)
                .param("acc", accountId)
                .param("gap", GAP_MINUTES)
                .param("keys", enabledKeys)
                .update() == 1;
    }

    /** Lần gần nhất của tài khoản. */
    @Transactional
    public Optional<Run> latest(long accountId) {
        expire(accountId);
        return jdbc.sql("SELECT status, received, chats, error, updated_at FROM phone_sync WHERE account_id = :acc ORDER BY id DESC LIMIT 1")
                .param("acc", accountId)
                .query((rs, n) -> new Run(rs.getString(1), rs.getInt(2), rs.getObject(3, Integer.class), rs.getString(4),
                        rs.getTimestamp(5).toInstant()))
                .optional();
    }

    /** Giao việc đang chờ cho bộ nối của tài khoản; mỗi việc chỉ giao một lần. */
    @Transactional
    Optional<Job> next(IngestRequest.Account account) {
        long acc = accountId(account);
        expire(acc);
        return jdbc.sql("UPDATE phone_sync SET status = 'running', updated_at = now() WHERE account_id = :acc AND status = 'requested' RETURNING id")
                .param("acc", acc)
                .query(Long.class)
                .optional()
                .map(id -> new Job(id, DAYS));
    }

    /** Ghi tiến độ; việc đã xong hoặc của tài khoản khác thì bỏ qua. */
    void report(IngestRequest.Account account, long id, String status, int received, Integer chats, String error) {
        if (status == null || !REPORTED.contains(status) || (error != null && !error.matches("[A-Z0-9_-]{1,60}"))) {
            throw new IngestService.BadRequestException("sai trạng thái");
        }
        jdbc.sql("""
                        UPDATE phone_sync SET status = :status, received = GREATEST(received, :received), chats = :chats, error = :error, updated_at = now()
                        WHERE id = :id AND account_id = :acc AND status NOT IN ('requested', 'done', 'failed')
                        """)
                .param("status", status)
                .param("received", received)
                .param("chats", chats)
                .param("error", error)
                .param("id", id)
                .param("acc", accountId(account))
                .update();
    }

    /** Tin cũ vừa tới: cập nhật số đếm và cho biết bộ nối còn sống. */
    void progress(IngestRequest.Account account, int count) {
        jdbc.sql("UPDATE phone_sync SET received = received + :n, updated_at = now() WHERE account_id = :acc AND status NOT IN ('requested', 'done', 'failed')")
                .param("n", count)
                .param("acc", accountId(account))
                .update();
    }

    private void expire(long accountId) {
        jdbc.sql("""
                        UPDATE phone_sync SET status = 'failed', error = 'BO_NOI_IM_LANG', updated_at = now()
                        WHERE account_id = :acc AND status NOT IN ('done', 'failed') AND updated_at < now() - make_interval(mins => :m)
                        """)
                .param("acc", accountId)
                .param("m", STALE_MINUTES)
                .update();
    }

    private long accountId(IngestRequest.Account a) {
        if (a == null) {
            throw new IngestService.BadRequestException("thiếu account");
        }
        return jdbc.sql("SELECT id FROM channel_account WHERE platform = :p AND external_key = :k AND active ORDER BY id LIMIT 1")
                .param("p", String.valueOf(a.platform()))
                .param("k", String.valueOf(a.key()))
                .query(Long.class)
                .optional()
                .orElseThrow(IngestService.UnknownAccountException::new);
    }
}
