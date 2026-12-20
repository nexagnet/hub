# CLAUDE.md: repo `hub`

Repo mới (20/12/2026), viết bằng **Java** (Spring Boot, cùng cách làm với `nexagnet/adh`). Trả lời người dùng bằng tiếng Việt, ngắn, dễ hiểu; giao diện 100% tiếng Việt ("trợ lý AI", không "bot"). Người dùng không đọc mã.

## Luật cứng mang từ adh (không nới)

- Không né phát hiện của nền tảng: không giả vân tay thiết bị, không ngẫu nhiên hóa thời gian để trông giống người, không proxy xoay, không xoay vòng tài khoản. Không giải hay né captcha.
- Mỗi tài khoản Zalo, tại mỗi thời điểm, chỉ MỘT hệ thống giữ quyền gửi (cờ nằm ở bộ nối). Kết quả gửi không rõ thì đánh dấu thất bại, KHÔNG BAO GIỜ tự gửi lại.
- KHÔNG BAO GIỜ tự động xóa số điện thoại của khách.
- AI chỉ nhận văn bản đã che, không bao giờ nhận số điện thoại, địa chỉ, mã Zalo, tên khách.
- Không đưa mật khẩu, khóa, token, mã tài khoản, số điện thoại hay dữ liệu khách thật vào repo, log hay PR.
- Mọi mã Zalo luôn đi kèm tài khoản; mỗi bảng có `workspace_id` khi là dữ liệu người dùng.
- Không đụng `legal-office` và máy MatBao ngoài thư mục bộ nối adh; việc ghi lên server hay Cloudflare phải được người dùng duyệt từng việc.

## Quy trình

- Mỗi việc một nhánh `claude/project-thread-*`, PR nhỏ, có test. Backend phải review kỹ và ghi kết quả vào mô tả PR.
- Migration đặt số theo thứ tự (`V1`, `V2`...), không đổi tên file đã gộp. Kiểm bằng `ls src/main/resources/db/migration`.
- Test cục bộ: `./mvnw verify` (JDK 25); chỉ có JDK 21 thì thêm `-Djava.version=21 -Dmaven.compiler.release=21`.
- Kết nối cơ sở dữ liệu: Postgres dùng chung nhiều dự án, mỗi dự án MỘT database và MỘT tài khoản riêng, tối đa 4 kết nối.
