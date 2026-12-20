package vn.nexagnet.hub.inbox;

import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Đường bộ nối đẩy tin về hộp thư. Yêu cầu phải có chữ ký HMAC (xem {@link Signature}).
 * Chưa đặt HUB_INGEST_SECRET thì đường này tắt (503).
 */
@RestController
@RequestMapping("/api/ingest")
public class IngestController {

    /** Tối đa 200 tin mỗi lần, mỗi tin tối đa 20.000 ký tự; 4 MB là mức trần thô của cả thân. */
    static final int MAX_BODY_BYTES = 4 * 1024 * 1024;

    private final IngestService service;
    private final JsonMapper json;
    private final String secret;

    public IngestController(IngestService service, JsonMapper json, @Value("${hub.ingest.secret:}") String secret) {
        this.service = service;
        this.json = json;
        this.secret = secret;
    }

    @PostMapping(value = "/messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> messages(
            @RequestHeader(name = "X-Hub-Timestamp", required = false) String timestamp,
            @RequestHeader(name = "X-Hub-Signature", required = false) String signature,
            @RequestBody byte[] body) {
        if (secret.isBlank()) {
            return ResponseEntity.status(503).body("disabled");
        }
        if (body.length > MAX_BODY_BYTES) {
            return ResponseEntity.status(413).body("too-large");
        }
        if (!Signature.valid(secret, timestamp, signature, body, Instant.now().getEpochSecond())) {
            return ResponseEntity.status(401).body("bad-signature");
        }
        IngestRequest req;
        try {
            req = json.readValue(body, IngestRequest.class);
        } catch (JacksonException e) {
            return ResponseEntity.badRequest().body("bad-json");
        }
        try {
            return ResponseEntity.ok(service.ingest(req));
        } catch (IngestService.UnknownAccountException e) {
            return ResponseEntity.status(404).body("unknown-account");
        } catch (IngestService.BadRequestException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
