package vn.nexagnet.hub.inbox;

/** Kết quả một lần đẩy: tin mới lưu, tin trùng (đã có), tin bỏ qua (loại chưa được duyệt hoặc thiếu trường). */
public record IngestResult(int stored, int duplicates, int skipped) {
}
