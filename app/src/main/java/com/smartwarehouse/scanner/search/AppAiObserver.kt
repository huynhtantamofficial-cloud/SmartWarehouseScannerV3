package com.smartwarehouse.scanner.search

import android.content.Context

object AppAiObserver {
    private var itemStartMs = 0L
    private var curItemId = ""
    private var rescanCount = 0
    private var clearCount = 0
    private var rotateSessionCount = 0
    private val qtyFreq = mutableMapOf<String, Int>()
    private val tipped = mutableSetOf<String>()

    private fun suggestOnce(ctx: Context, key: String, title: String, detail: String) {
        if (tipped.add(key)) AppAiMonitor.addIssue(ctx, "TOI_UU", title, detail)
    }

    @Synchronized fun onStartItem(itemId: String) {
        if (curItemId != itemId) {
            curItemId = itemId; itemStartMs = System.currentTimeMillis()
            rescanCount = 0; clearCount = 0
        }
    }

    @Synchronized fun onRescan(ctx: Context, itemId: String) {
        if (curItemId == itemId && ++rescanCount >= 2)
            suggestOnce(ctx, "rescan_$itemId", "Bấm Quét lại $rescanCount lần trên 1 tem", "Kiến nghị: tăng độ nét ảnh crop OCR hoặc chờ zoom xong mới tự quét.")
    }

    @Synchronized fun onRotate(ctx: Context) {
        if (++rotateSessionCount >= 2)
            suggestOnce(ctx, "rotate_session", "Phải xoay tay $rotateSessionCount ảnh trong 1 phiên", "Kiến nghị: kiểm tra lại auto-xoay dọc EXIF khi chụp/nhập ảnh Gửi 32.")
    }

    @Synchronized fun onClearField(ctx: Context, itemId: String) {
        if (curItemId == itemId && ++clearCount >= 2)
            suggestOnce(ctx, "clear_$itemId", "Phải xóa nhập lại $clearCount lần trên 1 ảnh", "Kiến nghị: chỉnh lại vùng chạm ô vàng OCR cho chính xác hơn.")
    }

    @Synchronized fun onFinishItem(ctx: Context, itemId: String, qty: String) {
        if (curItemId == itemId && itemStartMs > 0L) {
            val sec = (System.currentTimeMillis() - itemStartMs) / 1000L
            if (sec >= 12L)
                suggestOnce(ctx, "slow_item", "Nhập 1 tem mất ${sec}s", "Kiến nghị: tự lưu & nhảy ảnh sau ngay khi chạm chọn xong Số lượng.")
        }
        val q = qty.trim()
        if (q.isNotEmpty()) {
            val c = (qtyFreq[q] ?: 0) + 1; qtyFreq[q] = c
            if (c == 3) suggestOnce(ctx, "qty_$q", "Số lượng '$q' lặp lại 3 lần", "Kiến nghị: thêm hàng chip Số lượng hay dùng để chạm 1 phát ăn luôn.")
        }
    }
}
