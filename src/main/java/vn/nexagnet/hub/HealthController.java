package vn.nexagnet.hub;

import javax.sql.DataSource;
import java.sql.Connection;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Kiểm tra sống cho giám sát chéo (Worker Cloudflare) và Docker.
 * Trả 200 khi dịch vụ chạy và kết nối được Postgres; không trả dữ liệu khách.
 */
@RestController
public class HealthController {

    private final DataSource dataSource;

    public HealthController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @GetMapping("/healthz")
    public ResponseEntity<String> healthz() {
        try (Connection c = dataSource.getConnection()) {
            if (c.isValid(2)) {
                return ResponseEntity.ok("ok");
            }
        } catch (Exception e) {
            // Không ghi chi tiết lỗi ra ngoài (có thể lộ địa chỉ máy chủ).
        }
        return ResponseEntity.status(503).body("db-down");
    }
}
