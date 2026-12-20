package vn.nexagnet.hub.inbox;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Chữ ký bộ nối: HMAC-SHA256 của "thời điểm" + "." + thân yêu cầu, ghi dạng thập lục phân thường. */
final class Signature {

    /** Lệch giờ tối đa giữa bộ nối và hub, chống phát lại yêu cầu cũ. */
    static final long MAX_SKEW_SECONDS = 300;

    private Signature() {
    }

    static String sign(String secret, String timestamp, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update(timestamp.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) '.');
            return toHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Không tạo được chữ ký", e);
        }
    }

    /** So sánh thời gian cố định; thời điểm lệch quá {@link #MAX_SKEW_SECONDS} thì không hợp lệ. */
    static boolean valid(String secret, String timestamp, String signature, byte[] body, long nowEpochSeconds) {
        if (secret == null || secret.isBlank() || timestamp == null || signature == null) {
            return false;
        }
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return false;
        }
        if (Math.abs(nowEpochSeconds - ts) > MAX_SKEW_SECONDS) {
            return false;
        }
        String expected = sign(secret, timestamp, body);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), signature.toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    /** So sánh mã quản trị theo thời gian cố định. */
    static boolean sameToken(String expected, String given) {
        if (expected == null || expected.isBlank() || given == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }
}
