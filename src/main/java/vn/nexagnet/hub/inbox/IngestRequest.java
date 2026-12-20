package vn.nexagnet.hub.inbox;

import java.util.List;

/** Thân yêu cầu bộ nối đẩy tin về hộp thư. */
record IngestRequest(Account account, Long seq, List<Msg> messages) {

    record Account(String platform, String key) {
    }

    /** Một tin. {@code from} là người nhắn (mã của họ trong đúng tài khoản này). */
    record Msg(String externalId, Sender from, String direction, String kind, String text, String sentAt) {
    }

    record Sender(String externalId, String name) {
    }
}
