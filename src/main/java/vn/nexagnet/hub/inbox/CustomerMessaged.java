package vn.nexagnet.hub.inbox;

/** Khách vừa nhắn trong một cuộc trò chuyện. Chỉ có mã số và tên tài khoản của shop, không có nội dung tin hay tên khách. */
public record CustomerMessaged(long conversationId, String platform, String account) {
}
