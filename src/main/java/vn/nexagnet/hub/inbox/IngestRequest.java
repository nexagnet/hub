package vn.nexagnet.hub.inbox;

import java.util.List;

/** Thân yêu cầu bộ nối đẩy tin về hộp thư. */
record IngestRequest(Account account, Long seq, List<Msg> messages, Boolean history) {

    /** Tin cũ đồng bộ từ điện thoại: ghi sự kiện loại riêng để không ai xử lý như tin vừa tới. */
    boolean isHistory() {
        return Boolean.TRUE.equals(history);
    }

    record Account(String platform, String key) {
    }

    /** Một tin. Tin đến: {@code from} là khách. Tin shop gửi: {@code to} là khách. Mã của khách trong đúng tài khoản này. */
    record Msg(String externalId, Sender from, Sender to, String direction, String kind, String text, String sentAt) {
    }

    record Sender(String externalId, String name) {
    }
}
