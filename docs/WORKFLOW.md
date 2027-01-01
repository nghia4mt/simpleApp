# Quy trình dự án 5 giai đoạn

## Giai đoạn 1 — Tiếp nhận & đặc tả (orchestrator)
Đầu ra: spec ngắn gồm mục tiêu, acceptance criteria kiểm chứng được bằng test, out-of-scope.
Không có tiêu chí đo được → không tự chủ cao được; hãy lượng hoá hoặc hỏi lại đúng 1 lần (gom câu hỏi).

## Giai đoạn 2 — Khảo sát & chia việc (explore + orchestrator)
- `explore` quét hiện trạng: file liên quan, pattern sẵn có, điểm tích hợp.
- Orchestrator chia task theo DAG: độc lập → song song; đụng cùng file → nối tiếp. Mỗi task ghi rõ file phạm vi + tiêu chí xong.

## Giai đoạn 3 — Triển khai (backend/frontend, song song tối đa 4)
- Subagent OpenCode chạy cùng working tree với orchestrator → task song song bắt buộc có phạm vi file không giao nhau; đụng cùng file → tuần tự.
- Cần cô lập branch/worktree thật (thay đổi lớn/rủi ro cao) → dùng skill `orchestration` (Orca workers) hoặc tạo worktree rồi giao session riêng; không commit trực tiếp lên `main`.
- Mỗi worker: chỉ sửa trong phạm vi, bàn giao đúng format (kết quả / file đổi / bằng chứng / chưa xong-giả định).

## Giai đoạn 4 — Kiểm thử độc lập (tester)
- Tester chỉ đọc + chạy test (không sửa file), đối chiếu từng acceptance criteria → PASS/FAIL kèm bằng chứng lệnh.
- Lập danh sách ca kiểm thử (đường chính/biên/lỗi) và **đề xuất ca test còn thiếu bằng văn bản** (file đề xuất + input + kỳ vọng) để orchestrator giao worker bổ sung.
- Chạy test hiện có theo lệnh chuẩn ở AGENTS.md / skill `simpleapp-workflow`. Fail vì lỗi sản phẩm → trả lại worker sửa; fail vì test/đề xuất test sai → tester nêu rõ để orchestrator quyết.

## Giai đoạn 5 — Review & tích hợp (reviewer + orchestrator)
- Reviewer soát diff (đúng logic, regression, bảo mật, phạm vi thừa/thiếu), finding theo mức nghiêm trọng kèm `file:dòng`.
- Còn finding nghiêm trọng → quay lại giai đoạn 3. Hết → orchestrator hợp nhất, chạy lại toàn bộ test + build, phát hành báo cáo cuối.
- Tích hợp nhiều task cùng working tree: kiểm tra thứ tự/chồng lấn file; cần cô lập thật thì dùng worktree/Orca (skill `orchestration`).

## Lệnh verify chuẩn
Xem AGENTS.md mục 2 và `.github/workflows/build.yml` (nguồn chuẩn của CI). Nhanh: `.\gradlew.bat :patches:test :patches:buildAndroid --no-daemon` (Linux/macOS: `./gradlew :patches:test :patches:buildAndroid --no-daemon`). Đầy đủ theo CI: `.\gradlew.bat :extensions:facebook:test :extensions:gboard:test :extensions:messenger:test :extensions:instagram:test :patches:test :patches:buildAndroid --no-daemon` (Linux/macOS: `./gradlew :extensions:facebook:test :extensions:gboard:test :extensions:messenger:test :extensions:instagram:test :patches:test :patches:buildAndroid --no-daemon`).

## Agents mặc định
Mặc định: dùng OpenCode agents (`orchestrator` + `backend`/`frontend`/`tester`/`reviewer`).

## Báo cáo cuối (mẫu)
- Tóm tắt đạt/miss theo từng acceptance criteria.
- Danh sách file đã đổi theo task.
- Lệnh test/build đã chạy + kết quả.
- Giả định & quyết định tự đưa ra (để người dùng soát lại).
- Rủi ro còn lại + cách rollback.

## Khi nào đánh thức người dùng giữa chừng
Chỉ khi: mâu thuẫn đặc tả; cần quyền ngoài phạm vi (push/deploy/xoá dữ liệu/đụng vùng cấm); phát hiện rủi ro dữ liệu/bảo mật lớn.
