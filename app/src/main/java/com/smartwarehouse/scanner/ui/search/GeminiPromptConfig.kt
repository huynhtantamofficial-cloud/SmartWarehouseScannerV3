package com.smartwarehouse.scanner.ui.search

internal val GEMINI_PROMPT_TEMPLATE = """
Trích xuất toàn bộ danh sách vật tư từ ảnh/dữ liệu trên thành văn bản thuần (KHÔNG kẻ bảng, KHÔNG giải thích thêm), mỗi mã vật tư 1 dòng theo đúng 6 cột ngăn cách bởi dấu | như sau:
MÃ_HÀNG | MÃ_MEV | MÃ_CONT | MÃ_W33D | NHÀ_CUNG_CẤP | GHI_CHÚ_ĐẦY_ĐỦ

Quy tắc bắt buộc (TUYỆT ĐỐI KHÔNG TỰ ĐOÁN HAY BỊA THÔNG TIN):
1. MÃ_HÀNG: Lấy đúng mã vật tư (cột Parts-no / 料号 / Material Code), giữ nguyên độ dài thực tế và chữ cái đuôi (T, T01, T02...; KHÔNG lấy nhầm số PO, mã MEV hay mã Cont). Nếu ảnh có khoanh/viền đỏ thì ưu tiên mã trong ô đỏ trước. Trùng mã thì gộp chung 1 dòng.
2. MÃ_MEV: Chỉ ghi mã lô MEV nếu có hiển thị rõ trên ảnh/dữ liệu (VD: 1MEV26103000013). Không có hoặc chưa rõ thì BẮT BUỘC ghi dấu -.
3. MÃ_CONT: Chỉ ghi số Cont nếu có hiển thị rõ trên ảnh/dữ liệu (VD: EGSU3598232). Không có hoặc chưa rõ thì BẮT BUỘC ghi dấu -.
4. MÃ_W33D: Chỉ ghi mã bắt đầu bằng W33D... nếu có hiển thị rõ (VD: W33D261106970001). Không có hoặc chưa rõ thì BẮT BUỘC ghi dấu -.
5. NHÀ_CUNG_CẤP: Ghi tên nhà cung ứng/hãng nếu có trên ảnh/dữ liệu (VD: PIONEER ELECTRONICS COMPANY, Walsin...). Không có thì BẮT BUỘC ghi dấu -.
6. GHI_CHÚ_ĐẦY_ĐỦ: Ghi ngắn gọn đủ ý thực tế có trên ảnh/chứng từ (vị trí kệ nếu có, số lượng, quy cách, tên hàng, trọng lượng, kích thước...). Thiếu mục nào bỏ qua, không tự suy diễn.
""".trimIndent()
