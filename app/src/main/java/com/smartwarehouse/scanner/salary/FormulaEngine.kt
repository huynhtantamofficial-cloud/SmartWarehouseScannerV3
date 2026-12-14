package com.smartwarehouse.scanner.salary

import java.util.Calendar
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.round

object FormulaEngine {

    fun eval(
        expr: String,
        vars: Map<String, Double>,
        dayContexts: List<Map<String, Double>> = emptyList()
    ): Double {
        val trimmed = expr.trim()
        if (trimmed.isEmpty()) return 0.0
        val parser = Parser(trimmed, vars, dayContexts)
        val result = parser.parseOr()
        parser.skipWs()
        if (parser.pos < trimmed.length) {
            throw IllegalArgumentException("Ký tự thừa '${trimmed.substring(parser.pos)}'")
        }
        return if (result.isNaN() || result.isInfinite()) 0.0 else result
    }

    fun calculateMonth(
        profile: SalaryProfile,
        year: Int,
        month: Int,
        records: Map<String, WorkDayRecord>,
        dayFilter: (Int) -> Boolean = { true }
    ): MonthlyCalcResult {
        val errors = mutableListOf<String>()
        val paramMap = profile.params.associate { it.key to it.value }
        val cal = Calendar.getInstance()
        val maxDay = Calendar.getInstance().apply { set(year, month - 1, 1) }.getActualMaximum(Calendar.DAY_OF_MONTH)
        val sundaysCount = TimeHelper.countSundaysInMonth(year, month)

        val dayResults = mutableListOf<DailyCalcResult>()
        val dayContexts = mutableListOf<Map<String, Double>>()

        var totalCong = 0.0
        var totalCongQd = 0.0
        var totalOt = 0.0
        var totalHours = 0.0
        var sumDailyIncome = 0.0
        var workDays = 0
        var leaveDays = 0
        var offDays = 0

        for (day in 1..maxDay) {
            if (!dayFilter(day)) continue
            val key = makeDateKey(year, month, day)
            val rec = records[key] ?: continue

            cal.set(year, month - 1, day)
            val dow = cal.get(Calendar.DAY_OF_WEEK)
            val isSunday = dow == Calendar.SUNDAY
            val dowLabel = when (dow) {
                Calendar.SUNDAY -> "CN"
                Calendar.MONDAY -> "T2"
                Calendar.TUESDAY -> "T3"
                Calendar.WEDNESDAY -> "T4"
                Calendar.THURSDAY -> "T5"
                Calendar.FRIDAY -> "T6"
                else -> "T7"
            }

            val effCong = if (rec.hasWork) rec.cong else 0.0
            val effOt = if (rec.hasWork) rec.ot else 0.0
            val netHours = rec.netWorkHours()
            val grossHours = if (rec.hasWork) rec.grossHours() else 0.0

            val ctx = LinkedHashMap<String, Double>(paramMap)
            ctx["so_ngay_thang"] = maxDay.toDouble()
            ctx["so_cn_thang"] = sundaysCount.toDouble()
            ctx["cong"] = effCong
            ctx["ot"] = effOt
            ctx["gio"] = netHours
            ctx["gio_lam"] = netHours
            ctx["tong_gio_tai_xuong"] = grossHours
            ctx["gio_nghi"] = if (rec.hasWork) rec.breakHours else 0.0
            ctx["gio_tu"] = TimeHelper.toDecimalHour(rec.startTime)
            ctx["gio_den"] = TimeHelper.toDecimalHour(rec.endTime)
            ctx["ca"] = rec.shiftCode.toDouble()
            ctx["is_ca1"] = if (rec.shiftCode == 1) 1.0 else 0.0
            ctx["is_ca2"] = if (rec.shiftCode == 2) 1.0 else 0.0
            ctx["is_ca3"] = if (rec.shiftCode == 3) 1.0 else 0.0
            ctx["is_ca12"] = if (rec.shiftCode == 12) 1.0 else 0.0
            ctx["is_hc"] = if (rec.shiftCode == 0) 1.0 else 0.0
            ctx["is_cn"] = if (isSunday) 1.0 else 0.0
            ctx["is_le"] = if (rec.isHoliday) 1.0 else 0.0
            ctx["is_dem"] = if (rec.isNight) 1.0 else 0.0
            ctx["is_phep"] = if (rec.isLeave) 1.0 else 0.0
            ctx["is_nghi"] = if (rec.isOff) 1.0 else 0.0
            ctx["has_work"] = if (rec.hasWork) 1.0 else 0.0
            ctx["so_lan_bam_the"] = rec.punches.size.toDouble()

            for (def in profile.dailyInputs) {
                ctx[def.key] = rec.customInputs[def.key] ?: def.defaultValue
            }
            rec.customInputs.forEach { (k, v) -> ctx[k] = v }

            var dayErr: String? = null
            for (f in profile.daily) {
                try {
                    ctx[f.key] = eval(f.expr, ctx)
                } catch (e: Exception) {
                    ctx[f.key] = 0.0
                    if (dayErr == null) dayErr = "${f.key}: ${e.message}"
                    if (errors.size < 8) errors.add("Ngày $day [${f.key}]: ${e.message}")
                }
            }

            totalCong += effCong
            totalCongQd += ctx["cong_qd"] ?: effCong
            totalOt += effOt
            totalHours += netHours + effOt
            sumDailyIncome += ctx["thuc_nhan"] ?: 0.0
            if (rec.hasWork) workDays++
            if (rec.isLeave) leaveDays++
            if (rec.isOff) offDays++

            dayContexts.add(ctx)
            dayResults.add(DailyCalcResult(rec, day, dowLabel, isSunday, ctx, dayErr))
        }

        val mCtx = LinkedHashMap<String, Double>(paramMap)
        mCtx["so_ngay_thang"] = maxDay.toDouble()
        mCtx["so_cn_thang"] = sundaysCount.toDouble()
        mCtx["tong_cong"] = totalCong
        mCtx["tong_cong_qd"] = totalCongQd
        mCtx["tong_ot"] = totalOt
        mCtx["tong_gio"] = totalHours
        mCtx["so_ngay_lam"] = workDays.toDouble()
        mCtx["so_ngay_phep"] = leaveDays.toDouble()
        mCtx["so_ngay_nghi"] = offDays.toDouble()
        mCtx["tong_ngay_thu_nhap"] = sumDailyIncome

        for (f in profile.monthly) {
            try {
                mCtx[f.key] = eval(f.expr, mCtx, dayContexts)
            } catch (e: Exception) {
                mCtx[f.key] = 0.0
                if (errors.size < 8) errors.add("Tháng [${f.key}]: ${e.message}")
            }
        }

        return MonthlyCalcResult(
            profile = profile,
            year = year,
            month = month,
            daysInMonth = maxDay,
            sundaysInMonth = sundaysCount,
            days = dayResults,
            values = mCtx,
            totalCong = totalCong,
            totalCongQd = totalCongQd,
            totalOt = totalOt,
            totalHours = totalHours,
            sumDailyIncome = sumDailyIncome,
            errors = errors
        )
    }

    private class Parser(
        private val s: String,
        private val vars: Map<String, Double>,
        private val dayContexts: List<Map<String, Double>>
    ) {
        var pos = 0

        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun match(token: String): Boolean {
            skipWs()
            if (s.startsWith(token, pos)) {
                pos += token.length
                return true
            }
            return false
        }

        fun parseOr(): Double {
            var v = parseAnd()
            while (match("||")) {
                val r = parseAnd()
                v = if (v != 0.0 || r != 0.0) 1.0 else 0.0
            }
            return v
        }

        private fun parseAnd(): Double {
            var v = parseEquality()
            while (match("&&")) {
                val r = parseEquality()
                v = if (v != 0.0 && r != 0.0) 1.0 else 0.0
            }
            return v
        }

        private fun parseEquality(): Double {
            var v = parseComparison()
            while (true) {
                v = when {
                    match("==") -> if (abs(v - parseComparison()) < 1e-9) 1.0 else 0.0
                    match("!=") -> if (abs(v - parseComparison()) >= 1e-9) 1.0 else 0.0
                    else -> return v
                }
            }
        }

        private fun parseComparison(): Double {
            var v = parseAddSub()
            while (true) {
                v = when {
                    match(">=") -> if (v >= parseAddSub() - 1e-9) 1.0 else 0.0
                    match("<=") -> if (v <= parseAddSub() + 1e-9) 1.0 else 0.0
                    match(">") -> if (v > parseAddSub()) 1.0 else 0.0
                    match("<") -> if (v < parseAddSub()) 1.0 else 0.0
                    else -> return v
                }
            }
        }

        private fun parseAddSub(): Double {
            var v = parseMulDiv()
            while (true) {
                v = when {
                    match("+") -> v + parseMulDiv()
                    match("-") -> v - parseMulDiv()
                    else -> return v
                }
            }
        }

        private fun parseMulDiv(): Double {
            var v = parseUnary()
            while (true) {
                v = when {
                    match("*") -> v * parseUnary()
                    match("/") -> {
                        val d = parseUnary()
                        if (abs(d) < 1e-12) 0.0 else v / d
                    }
                    else -> return v
                }
            }
        }

        private fun parseUnary(): Double = when {
            match("+") -> parseUnary()
            match("-") -> -parseUnary()
            else -> parsePrimary()
        }

        private fun parsePrimary(): Double {
            skipWs()
            if (pos >= s.length) throw IllegalArgumentException("Thiếu toán hạng")
            if (match("(")) {
                val v = parseOr()
                if (!match(")")) throw IllegalArgumentException("Thiếu dấu ')'")
                return v
            }
            val start = pos
            val ch = s[pos]
            if (ch.isDigit() || ch == '.') {
                while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                return s.substring(start, pos).toDoubleOrNull()
                    ?: throw IllegalArgumentException("Số không hợp lệ")
            }
            if (ch.isLetter() || ch == '_') {
                while (pos < s.length && (s[pos].isLetterOrDigit() || s[pos] == '_')) pos++
                val name = s.substring(start, pos)
                skipWs()
                if (match("(")) {
                    return when (name) {
                        "sum" -> {
                            val args = readRawArgs()
                            if (args.size != 1) throw IllegalArgumentException("sum cần 1 tham số")
                            dayContexts.sumOf { eval(args[0], it) }
                        }
                        "sum_if" -> {
                            val args = readRawArgs()
                            if (args.size != 2) throw IllegalArgumentException("sum_if cần 2 tham số")
                            dayContexts.sumOf { if (eval(args[0], it) != 0.0) eval(args[1], it) else 0.0 }
                        }
                        "count_if" -> {
                            val args = readRawArgs()
                            if (args.size != 1) throw IllegalArgumentException("count_if cần 1 tham số")
                            dayContexts.count { eval(args[0], it) != 0.0 }.toDouble()
                        }
                        else -> {
                            val args = parseEvalArgs()
                            when (name) {
                                "if" -> if (args.size >= 3) (if (args[0] != 0.0) args[1] else args[2]) else 0.0
                                "min" -> args.minOrNull() ?: 0.0
                                "max" -> args.maxOrNull() ?: 0.0
                                "abs" -> abs(args.firstOrNull() ?: 0.0)
                                "floor" -> floor(args.firstOrNull() ?: 0.0)
                                "ceil" -> ceil(args.firstOrNull() ?: 0.0)
                                "round" -> {
                                    val x = args.firstOrNull() ?: 0.0
                                    val dec = args.getOrNull(1)?.toInt() ?: 0
                                    val p = 10.0.pow(dec)
                                    round(x * p) / p
                                }
                                else -> throw IllegalArgumentException("Không rõ hàm '$name'")
                            }
                        }
                    }
                }
                return vars[name] ?: 0.0
            }
            throw IllegalArgumentException("Không hiểu ký tự '$ch'")
        }

        private fun parseEvalArgs(): List<Double> {
            val list = mutableListOf<Double>()
            if (match(")")) return list
            while (true) {
                list.add(parseOr())
                if (match(")")) return list
                if (!match(",")) throw IllegalArgumentException("Thiếu dấu ',' trong hàm")
            }
        }

        private fun readRawArgs(): List<String> {
            val list = mutableListOf<String>()
            skipWs()
            if (pos < s.length && s[pos] == ')') {
                pos++
                return list
            }
            var depth = 0
            var start = pos
            while (pos < s.length) {
                when (s[pos]) {
                    '(' -> depth++
                    ')' -> {
                        if (depth == 0) {
                            list.add(s.substring(start, pos).trim())
                            pos++
                            return list
                        }
                        depth--
                    }
                    ',' -> if (depth == 0) {
                        list.add(s.substring(start, pos).trim())
                        start = pos + 1
                    }
                }
                pos++
            }
            throw IllegalArgumentException("Thiếu dấu ')' đóng hàm")
        }
    }
}
