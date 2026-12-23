package vn.nexagnet.hub.inbox;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Postgres nhúng cho test, mỗi lớp test một bản, chạy toàn bộ migration của hub. Không chạy được bằng root. */
public final class TestDb {

    private static EmbeddedPostgres pg;

    private TestDb() {
    }

    static synchronized DataSource dataSource() throws IOException {
        if (pg == null) {
            pg = EmbeddedPostgres.builder().start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    pg.close();
                } catch (IOException ignored) {
                    // đang tắt
                }
            }));
            Flyway.configure().dataSource(pg.getPostgresDatabase()).load().migrate();
        }
        return pg.getPostgresDatabase();
    }

    public static JdbcClient clean() throws IOException {
        JdbcClient jdbc = JdbcClient.create(dataSource());
        jdbc.sql("TRUNCATE phone_sync, event, message, conversation, identity, channel_account RESTART IDENTITY CASCADE").update();
        return jdbc;
    }
}
