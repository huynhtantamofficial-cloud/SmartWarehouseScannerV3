package com.smartwarehouse.scanner.salary

data class SalaryForecast(
    val oneNormalDay: Double,
    val oneSundayDay: Double,
    val oneWeekTotal: Double,
    val oneWeekDailyOnly: Double,
    val oneMonthTotal: Double,
    val oneMonthBasePay: Double,
    val oneMonthOtPay: Double,
    val oneMonthAllowance: Double,
    val oneMonthDeduction: Double,
    val totalCongQd: Double,
    val totalOtHours: Double
)

object SalarySimulator {

    /**
     * Chạy mô phỏng thu nhập 1 ngày / 1 tuần / 1 tháng dựa trên đúng công thức của profile hiện tại.
     */
    fun simulate(
        profile: SalaryProfile,
        weekdaysPerMonth: Int = 26,
        sundaysPerMonth: Int = 4,
        otHoursPerDay: Double = 0.0,
        nightDaysPerMonth: Int = 0,
        weekdaysPerWeek: Int = 6
    ): SalaryForecast {
        // Tháng 11/2026 có 5 Chủ nhật (1, 8, 15, 22, 29) và 25 ngày thường; Tháng 06/2026 có 4 Chủ nhật (7, 14, 21, 28) và 26 ngày thường
        val useFiveSundays = sundaysPerMonth >= 5
        val simYear = 2026
        val simMonth = if (useFiveSundays) 11 else 6
        val sundayDays = if (useFiveSundays) listOf(1, 8, 15, 22, 29) else listOf(7, 14, 21, 28)
        val maxDay = if (useFiveSundays) 30 else 30

        val records = LinkedHashMap<String, WorkDayRecord>()
        var addedWeekdays = 0
        var addedNights = 0

        for (d in 1..maxDay) {
            if (d in sundayDays) continue
            if (addedWeekdays >= weekdaysPerMonth) break
            val status = if (addedNights < nightDaysPerMonth) {
                addedNights++
                WorkStatus.NIGHT
            } else {
                WorkStatus.WORK
            }
            val key = makeDateKey(simYear, simMonth, d)
            records[key] = WorkDayRecord(key, status, cong = 1.0, ot = otHoursPerDay)
            addedWeekdays++
        }

        val activeSundays = sundayDays.take(sundaysPerMonth.coerceIn(0, sundayDays.size))
        for (sd in activeSundays) {
            val key = makeDateKey(simYear, simMonth, sd)
            records[key] = WorkDayRecord(key, WorkStatus.WORK, cong = 1.0, ot = otHoursPerDay)
        }

        val res = FormulaEngine.calculateMonth(profile, simYear, simMonth, records)
        val v = res.values

        val normalDays = res.days.filter { !it.isSunday }
        val sunDays = res.days.filter { it.isSunday }

        val oneNormal = normalDays.firstOrNull()?.values?.get("thuc_nhan") ?: 0.0
        val oneSunday = sunDays.firstOrNull()?.values?.get("thuc_nhan") ?: (oneNormal * 2.0)

        val monthTotal = v["thuc_linh"] ?: v["tong_thu_nhap"] ?: res.sumDailyIncome
        val monthBase = v["luong_chinh"] ?: 0.0
        val monthOt = v["tong_ot"] ?: 0.0
        val monthPc = v["tong_pc"] ?: 0.0
        val monthDed = v["tong_tru"] ?: 0.0

        // Phần phụ cấp cố định theo tháng (không nằm trong sumDailyIncome)
        val monthlyFixedExtra = ((v["tong_thu_nhap"] ?: res.sumDailyIncome) - res.sumDailyIncome).coerceAtLeast(0.0)
        val weekWeekdays = normalDays.take(weekdaysPerWeek.coerceIn(0, 6)).sumOf { it.values["thuc_nhan"] ?: 0.0 }
        val weekSunday = if (sundaysPerMonth > 0) oneSunday else 0.0
        val weekDailyOnly = weekWeekdays + weekSunday
        val weekTotal = weekDailyOnly + (monthlyFixedExtra / 4.0) - (monthDed / 4.0)

        return SalaryForecast(
            oneNormalDay = oneNormal,
            oneSundayDay = oneSunday,
            oneWeekTotal = weekTotal.coerceAtLeast(0.0),
            oneWeekDailyOnly = weekDailyOnly,
            oneMonthTotal = monthTotal,
            oneMonthBasePay = monthBase,
            oneMonthOtPay = monthOt,
            oneMonthAllowance = monthPc,
            oneMonthDeduction = monthDed,
            totalCongQd = res.totalCongQd,
            totalOtHours = res.totalOt
        )
    }

    /**
     * Tạo nhanh SalaryProfile hoàn chỉnh từ form nhập thủ công (Phương pháp 1).
     */
    fun buildManualProfile(
        profileName: String,
        company: String,
        empName: String,
        empId: String,
        role: String,
        luongCb: Double,
        congChuan: Double,
        hoursPerDay: Double,
        hsCn: Double,
        hsOtThuong: Double,
        hsOtCn: Double,
        pcCaDemPercent: Double,
        monthlyAllowances: List<Pair<String, Double>>,
        dailyAllowancePerCong: Double,
        deductBhxh105: Boolean
    ): SalaryProfile {
        val params = mutableListOf(
            SalaryParam("luong_cb", "Lương cơ bản", luongCb),
            SalaryParam("cong_chuan", "Ngày công chuẩn", congChuan),
            SalaryParam("hs_cn", "Hệ số công Chủ nhật", hsCn),
            SalaryParam("hs_ot_thuong", "Hệ số OT ngày thường", hsOtThuong),
            SalaryParam("hs_ot_cn", "Hệ số OT Chủ nhật", hsOtCn),
            SalaryParam("pc_dem_pct", "Phụ cấp ca đêm (%)", pcCaDemPercent),
            SalaryParam("pc_ngay_cong", "Phụ cấp theo ngày công", dailyAllowancePerCong)
        )

        val cleanMonthly = monthlyAllowances.filter { it.first.isNotBlank() && it.second != 0.0 }
        cleanMonthly.forEachIndexed { idx, (label, amount) ->
            params.add(SalaryParam("pc_thang_${idx + 1}", label.trim(), amount))
        }

        val daily = listOf(
            FormulaEntry("luong_1_cong", "luong_cb / cong_chuan"),
            FormulaEntry("luong_1_gio", "luong_1_cong / ${formatNum(hoursPerDay)}"),
            FormulaEntry("cong_qd", "cong * if(is_cn == 1, hs_cn, 1)"),
            FormulaEntry("tien_cong", "cong_qd * luong_1_cong"),
            FormulaEntry("tien_dem", "if(is_dem == 1, cong * luong_1_cong * (pc_dem_pct / 100), 0)"),
            FormulaEntry("tien_ot", "ot * luong_1_gio * if(is_cn == 1, hs_ot_cn, hs_ot_thuong)"),
            FormulaEntry("phu_cap", "(cong * pc_ngay_cong) + tien_dem"),
            FormulaEntry("thuc_nhan", "tien_cong + tien_ot + phu_cap")
        )

        val monthly = mutableListOf(
            FormulaEntry("luong_1_cong", "luong_cb / cong_chuan"),
            FormulaEntry("ot_thuong_h", "sum_if(is_cn == 0, ot)"),
            FormulaEntry("ot_cn_h", "sum_if(is_cn == 1, ot)"),
            FormulaEntry("luong_chinh", "sum(tien_cong)"),
            FormulaEntry("pc_theo_ngay", "sum(phu_cap)")
        )

        val pcSumTerms = mutableListOf("pc_theo_ngay")
        cleanMonthly.forEachIndexed { idx, _ ->
            pcSumTerms.add("pc_thang_${idx + 1}")
        }
        monthly.add(FormulaEntry("tong_pc", pcSumTerms.joinToString(" + ")))
        monthly.add(FormulaEntry("tien_ot_thuong", "ot_thuong_h * (luong_1_cong / ${formatNum(hoursPerDay)}) * hs_ot_thuong"))
        monthly.add(FormulaEntry("tien_ot_cn", "ot_cn_h * (luong_1_cong / ${formatNum(hoursPerDay)}) * hs_ot_cn"))
        monthly.add(FormulaEntry("tong_ot", "tien_ot_thuong + tien_ot_cn"))
        monthly.add(FormulaEntry("tong_thu_nhap", "luong_chinh + tong_pc + tong_ot"))
        monthly.add(FormulaEntry("bhbb", if (deductBhxh105) "round(luong_cb * 0.105)" else "0"))
        monthly.add(FormulaEntry("thue_tncn", "0"))
        monthly.add(FormulaEntry("tam_ung", "0"))
        monthly.add(FormulaEntry("tru_khac", "0"))
        monthly.add(FormulaEntry("tong_tru", "bhbb + thue_tncn + tam_ung + tru_khac"))
        monthly.add(FormulaEntry("thuc_linh", "tong_thu_nhap - tong_tru"))

        val incomeRows = mutableListOf(
            PayslipRow("1", "Lương chính", "{tong_cong_qd} công × {luong_1_cong}", "luong_chinh", true),
            PayslipRow("2", "Phụ cấp", "", "tong_pc", true)
        )
        var subIdx = 1
        cleanMonthly.forEachIndexed { idx, (label, _) ->
            incomeRows.add(PayslipRow("2,$subIdx", label, "", "pc_thang_${idx + 1}", false))
            subIdx++
        }
        if (dailyAllowancePerCong > 0.0 || pcCaDemPercent > 0.0) {
            incomeRows.add(PayslipRow("2,$subIdx", "Phụ cấp theo công & ca đêm", "{tong_cong} công", "pc_theo_ngay", false))
        }
        incomeRows.add(PayslipRow("3", "Tăng ca", "", "tong_ot", true))
        incomeRows.add(PayslipRow("3,1", "Tăng ca ngày thường", "{ot_thuong_h}h", "tien_ot_thuong", false))
        incomeRows.add(PayslipRow("3,2", "Tăng ca Chủ nhật", "{ot_cn_h}h", "tien_ot_cn", false))

        val dedRows = listOf(
            PayslipRow("1", "Bảo hiểm bắt buộc", if (deductBhxh105) "10,5% lương CB" else "", "bhbb", false),
            PayslipRow("2", "Thuế thu nhập cá nhân", "", "thue_tncn", false),
            PayslipRow("3", "Tạm ứng", "", "tam_ung", false),
            PayslipRow("4", "Khác", "", "tru_khac", false)
        )

        return SalaryProfile(
            id = "pf_${System.currentTimeMillis()}",
            profileName = profileName.ifBlank { company.ifBlank { "Mẫu lương thủ công" } },
            meta = SalaryMeta(
                company = company,
                address = "",
                empId = empId,
                empName = empName,
                role = role,
                hoursPerDay = hoursPerDay
            ),
            params = params,
            daily = daily,
            monthly = monthly,
            payslipIncome = incomeRows,
            payslipDeductions = dedRows
        )
    }

    fun defaultXpPowerMags(): SalaryProfile = buildManualProfile(
        profileName = "XP Power - Lầu 3 Mags (CN x2)",
        company = "XP Power (Vietnam)",
        empName = "Huỳnh Tấn Tam",
        empId = "",
        role = "Lầu 3 - Mags",
        luongCb = 7200000.0,
        congChuan = 26.0,
        hoursPerDay = 8.0,
        hsCn = 2.0,
        hsOtThuong = 1.5,
        hsOtCn = 2.0,
        pcCaDemPercent = 30.0,
        monthlyAllowances = listOf(
            "Phụ cấp chuyên cần" to 300000.0,
            "Phụ cấp đi lại, nhà ở" to 250000.0,
            "Phụ cấp hỗ trợ Mags (cuộn dây)" to 500000.0
        ),
        dailyAllowancePerCong = 0.0,
        deductBhxh105 = false
    )
}
