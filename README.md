# Template: Hệ thống Sub-agent chuyên nghiệp cho OpenCode

Bộ khung quy trình làm việc bằng agent cho dự án web app: 1 orchestrator (primary) điều phối,
các subagent chuyên biệt làm việc song song trong worktree riêng, có cổng test + review độc lập,
người dùng chỉ nhận báo cáo cuối.

## Cài vào dự án thật (3 bước)
1. Copy toàn bộ thư mục này vào gốc dự án đích (ghi đè `opencode.jsonc` nếu trùng — hãy gộp thủ công để giữ cấu hình cũ).
2. Mở `AGENTS.md`, điền thông tin thật: stack, lệnh cài/build/test/lint, cấu trúc thư mục, vùng cấm sửa.
3. Mở OpenCode trong dự án. Config được nạp lại tự động khi lưu file (hoặc gõ `/reload`). Agent mặc định là `orchestrator`.

## Cấu trúc
- `opencode.jsonc` — cấu hình gốc: agent mặc định, nạp `AGENTS.md`, hàng rào quyền (push/deploy/xoá/.env phải hỏi duyệt).
- `AGENTS.md` — quy ước dự án mọi agent phải tuân theo (đây là file quan trọng nhất cần điền kỹ).
- `.opencode/agents/orchestrator.md` — primary: lập đặc tả → chia task → giao việc → tích hợp → báo cáo cuối.
- `.opencode/agents/backend.md`, `frontend.md` — worker triển khai 1 task trong phạm vi được giao.
- `.opencode/agents/tester.md` — kiểm thử độc lập, không sửa code tính năng.
- `.opencode/agents/reviewer.md` — review chỉ đọc (deny edit + deny shell).
- `docs/WORKFLOW.md` — mô tả quy trình 5 giai đoạn + hợp đồng bàn giao.

Dùng thêm 2 subagent built-in của OpenCode: `explore` (chỉ đọc, quét codebase) và `general` (nghiên cứu đa bước
khi cần một tay linh hoạt). Không cần tự tạo lại.

## Chạy thử vòng đầu tiên
Chọn 1 tính năng nhỏ, có acceptance criteria đo bằng test được, rồi nhắn orchestrator, ví dụ:

> "Làm tính năng đăng xuất. Tiêu chí xong: bấm Đăng xuất thì token bị thu hồi, quay về màn hình đăng nhập, có test phủ cả 2 hành vi. Chỉ báo cáo khi xong toàn bộ."

## Nguyên tắc cốt lõi
- **Tự chủ trong hàng rào**: agent tự chạy hết quy trình, nhưng push/deploy/xoá dữ liệu/đụng `.env` luôn phải hỏi duyệt.
- **Không tự chấm bài**: người code ≠ người test ≠ người review.
- **Chỉ tin bằng chứng**: "đã xong" phải kèm output test/build thật.
- **Song song có kỷ luật**: task độc lập mới chạy song song (tối đa 4); đụng cùng file thì nối tiếp.
