package vn.nexagnet.hub.inbox;

import java.time.Instant;
import java.util.function.Function;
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
    private final PhoneSync phoneSync;
    private final JsonMapper json;
    private final String secret;

    public IngestController(IngestService service, PhoneSync phoneSync, JsonMapper json, @Value("${hub.ingest.secret:}") String secret) {
        this.service = service;
        this.phoneSync = phoneSync;
        this.json = json;
        this.secret = secret;
    }

    /** Thân yêu cầu của hai đường đồng bộ tin cũ. */
    record SyncBody(IngestRequest.Account account, Long id, String status, Integer received, Integer chats, String error) {
    }

    @PostMapping(value = "/messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> messages(
            @RequestHeader(name = "X-Hub-Timestamp", required = false) String timestamp,
            @RequestHeader(name = "X-Hub-Signature", required = false) String signature,
            @RequestBody byte[] body) {
        return signed(timestamp, signature, body, IngestRequest.class, req -> {
            IngestResult r = service.ingest(req);
            if (req.isHistory()) {
                phoneSync.progress(req.account(), r.stored() + r.duplicates());
            }
            return ResponseEntity.ok(r);
        });
    }

    /** Bộ nối hỏi có ai bấm "Đồng bộ tin cũ" không: 200 kèm việc, hoặc 204. */
    @PostMapping(value = "/phone-sync/next", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> nextSync(
            @RequestHeader(name = "X-Hub-Timestamp", required = false) String timestamp,
            @RequestHeader(name = "X-Hub-Signature", required = false) String signature,
            @RequestBody byte[] body) {
        return signed(timestamp, signature, body, SyncBody.class, req -> {
            var job = phoneSync.next(req.account());
            return job.isPresent() ? ResponseEntity.ok(job.get()) : ResponseEntity.noContent().build();
        });
    }

    @PostMapping(value = "/phone-sync/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> syncStatus(
            @RequestHeader(name = "X-Hub-Timestamp", required = false) String timestamp,
            @RequestHeader(name = "X-Hub-Signature", required = false) String signature,
            @RequestBody byte[] body) {
        return signed(timestamp, signature, body, SyncBody.class, req -> {
            phoneSync.report(req.account(), req.id() == null ? 0 : req.id(), req.status(),
                    req.received() == null ? 0 : req.received(), req.chats(), req.error());
            return ResponseEntity.ok().build();
        });
    }

    /** Kiểm chữ ký rồi mới đọc thân; lỗi thường gặp thành mã trả lời ngắn. */
    private <T> ResponseEntity<?> signed(String timestamp, String signature, byte[] body, Class<T> type,
                                         Function<T, ResponseEntity<?>> action) {
        if (secret.isBlank()) {
            return ResponseEntity.status(503).body("disabled");
        }
        if (body.length > MAX_BODY_BYTES) {
            return ResponseEntity.status(413).body("too-large");
        }
        if (!Signature.valid(secret, timestamp, signature, body, Instant.now().getEpochSecond())) {
            return ResponseEntity.status(401).body("bad-signature");
        }
        T req;
        try {
            req = json.readValue(body, type);
        } catch (JacksonException e) {
            return ResponseEntity.badRequest().body("bad-json");
        }
        if (req == null) {
            return ResponseEntity.badRequest().body("bad-json");
        }
        try {
            return action.apply(req);
        } catch (IngestService.UnknownAccountException e) {
            return ResponseEntity.status(404).body("unknown-account");
        } catch (IngestService.BadRequestException e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }
}
