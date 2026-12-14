package com.smartwarehouse.scanner.salary

import kotlin.math.abs
import kotlin.math.round

object VietnameseMoney {
    private val DIGITS = arrayOf("không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín")
    private val UNITS = arrayOf("", "nghìn", "triệu", "tỷ", "nghìn tỷ", "triệu tỷ")

    fun toWords(amount: Double): String {
        if (amount.isNaN() || amount.isInfinite()) return "Không đồng"
        val rounded = round(amount).toLong()
        if (rounded == 0L) return "Không đồng"
        val isNeg = rounded < 0L
        var n = abs(rounded)

        val groups = mutableListOf<Int>()
        while (n > 0L) {
            groups.add((n % 1000L).toInt())
            n /= 1000L
        }

        val parts = mutableListOf<String>()
        for (i in groups.indices.reversed()) {
            val g = groups[i]
            if (g == 0) continue
            val needFull = i < groups.size - 1
            val text = readThreeDigits(g, needFull)
            if (text.isNotEmpty()) {
                val unit = UNITS.getOrElse(i) { "" }
                parts.add(if (unit.isNotEmpty()) "$text $unit" else text)
            }
        }

        val joined = parts.joinToString(" ").trim().replace(Regex("\\s+"), " ")
        val prefixed = if (isNeg) "âm $joined" else joined
        val capitalized = prefixed.replaceFirstChar { it.uppercaseChar() }
        return "$capitalized đồng"
    }

    private fun readThreeDigits(num: Int, fullHundreds: Boolean): String {
        val h = num / 100
        val t = (num % 100) / 10
        val u = num % 10
        val sb = StringBuilder()

        if (h > 0 || fullHundreds) {
            sb.append(DIGITS[h]).append(" trăm")
        }

        if (t > 1) {
            if (sb.isNotEmpty()) sb.append(" ")
            sb.append(DIGITS[t]).append(" mươi")
            when (u) {
                1 -> sb.append(" mốt")
                4 -> sb.append(" tư")
                5 -> sb.append(" lăm")
                in 2..9 -> sb.append(" ").append(DIGITS[u])
            }
        } else if (t == 1) {
            if (sb.isNotEmpty()) sb.append(" ")
            sb.append("mười")
            when (u) {
                5 -> sb.append(" lăm")
                in 1..9 -> sb.append(" ").append(DIGITS[u])
            }
        } else if (u > 0) {
            if (sb.isNotEmpty()) sb.append(" lẻ ")
            sb.append(DIGITS[u])
        }

        return sb.toString().trim()
    }
}
