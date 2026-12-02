package com.smartwarehouse.scanner.ui.search

internal val GEMINI_PROMPT_TEMPLATE = """
Trích xuất toàn bộ danh sách vật tư từ ảnh/dữ liệu trên thành văn bản thuần (KHÔNG kẻ bảng, KHÔNG giải thích thêm), mỗi mã vật tư 1 dòng theo đúng 4 cột ngăn cách bởi dấu | như sau:
MÃ_HÀNG | MÃ_MEV | KHU_VỰC_TÌM | GHI_CHÚ_ĐẦY_ĐỦ

Quy tắc bắt buộc (TUYỆT ĐỐI KHÔNG TỰ ĐOÁN HAY BỊA THÔNG TIN):
1. MÃ_HÀNG: Lấy đúng mã vật tư (cột Parts-no / 料号 / Material Code), giữ nguyên độ dài thực tế (kể cả dưới 13 ký tự hoặc có kèm chữ cái, KHÔNG lấy nhầm số PO hay mã MEV). Nếu cùng 1 mã hàng nằm ở nhiều thùng thì gộp chung thành 1 dòng.
2. MÃ_MEV: Chỉ ghi mã lô MEV nếu có hiển thị rõ trên ảnh/dữ liệu (VD: 1MEV26103000013). Nếu không có hoặc chưa rõ thì BẮT BUỘC ghi dấu -.
3. KHU_VỰC_TÌM: Chỉ ghi 1 trong 4 khu vực (Kho tạm | Pallet QC | Pallet dưới A Trung | Dưới ép nhựa) NẾU trên ảnh/dữ liệu có ghi rõ vị trí. Nếu chưa rõ khu vực thì BẮT BUỘC ghi dấu - (không tự đoán bừa để người dùng tự cập nhật sau).
4. GHI_CHÚ_ĐẦY_ĐỦ: Ghi rõ toàn bộ thông tin thực tế có trên chứng từ/tem theo thứ tự: Số thùng • Số lượng từng thùng & tổng SL • Quy cách/Tên hàng • Trọng lượng (nặng bao nhiêu kg, GW/NW) • Kích thước thùng (Dài x Rộng x Cao, cm/mm). Chứng từ thiếu mục nào thì bỏ qua mục đó, không tự suy diễn.
""".trimIndent()
