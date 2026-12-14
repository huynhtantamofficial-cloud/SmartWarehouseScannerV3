package com.smartwarehouse.scanner.salary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun SalaryMainDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val loaded = remember { SalaryStore.loadProfiles(ctx) }
    var profiles by remember { mutableStateOf(loaded.first) }
    var activeId by remember { mutableStateOf(loaded.second) }
    val activeProfile = remember(profiles, activeId) {
        profiles.firstOrNull { it.id == activeId } ?: profiles.firstOrNull()
    }

    var tabIndex by remember { mutableIntStateOf(if (loaded.first.isEmpty()) 2 else 0) }

    val initCal = remember { Calendar.getInstance() }
    var year by remember { mutableIntStateOf(initCal.get(Calendar.YEAR)) }
    var month by remember { mutableIntStateOf(initCal.get(Calendar.MONTH) + 1) }

    var records by remember(year, month) {
        mutableStateOf(SalaryStore.loadMonthRecords(ctx, year, month))
    }
    var isPaid by remember(activeProfile?.id, year, month) {
        mutableStateOf(SalaryStore.isMonthPaid(ctx, activeProfile?.id.orEmpty(), year, month))
    }

    val monthlyResult = remember(activeProfile, year, month, records) {
        activeProfile?.let { FormulaEngine.calculateMonth(it, year, month, records) }
    }

    var payslipPayload by remember { mutableStateOf<Pair<MonthlyCalcResult, String>?>(null) }

    val todaySubtitle = remember {
        SimpleDateFormat("EEEE, dd/MM", Locale("vi", "VN")).format(Date())
            .replaceFirstChar { it.uppercaseChar() }
    }

    fun shiftMonth(delta: Int) {
        val c = Calendar.getInstance().apply {
            set(year, month - 1, 1)
            add(Calendar.MONTH, delta)
        }
        year = c.get(Calendar.YEAR)
        month = c.get(Calendar.MONTH) + 1
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                Surface(color = Color.White, shadowElevation = 2.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SalaryGreenBg,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.EventAvailable, null, tint = SalaryGreen, modifier = Modifier.size(22.dp))
                                }
                            }
                            Column {
                                Text(
                                    when (tabIndex) {
                                        1 -> "Báo cáo & Thống kê"
                                        2 -> "Công thức & Dự tính"
                                        else -> "Sổ Chấm Công"
                                    },
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1A1C1E)
                                )
                                Text(
                                    "$todaySubtitle · ${activeProfile?.profileName ?: "Chưa nạp JSON"}",
                                    fontSize = 11.5.sp,
                                    color = Color(0xFF607D8B),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, "Đóng", tint = Color(0xFF455A64))
                        }
                    }
                }
            },
            bottomBar = {
                NavigationBar(
                    containerColor = Color.White,
                    tonalElevation = 6.dp
                ) {
                    NavigationBarItem(
                        selected = tabIndex == 0,
                        onClick = { tabIndex = 0 },
                        icon = { Icon(Icons.Default.Home, "Trang chủ") },
                        label = { Text("Trang chủ", fontSize = 11.5.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = SalaryGreen,
                            selectedTextColor = SalaryGreen,
                            indicatorColor = SalaryGreenBg
                        )
                    )
                    NavigationBarItem(
                        selected = tabIndex == 1,
                        onClick = { tabIndex = 1 },
                        icon = { Icon(Icons.Default.BarChart, "Báo cáo") },
                        label = { Text("Báo cáo", fontSize = 11.5.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = SalaryGreen,
                            selectedTextColor = SalaryGreen,
                            indicatorColor = SalaryGreenBg
                        )
                    )
                    NavigationBarItem(
                        selected = tabIndex == 2,
                        onClick = { tabIndex = 2 },
                        icon = { Icon(Icons.Default.Settings, "Cài đặt") },
                        label = { Text("Cài đặt", fontSize = 11.5.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = SalaryGreen,
                            selectedTextColor = SalaryGreen,
                            indicatorColor = SalaryGreenBg
                        )
                    )
                }
            },
            containerColor = Color(0xFFF4F6F8)
        ) { innerPadding ->
            Box(Modifier.fillMaxSize().padding(innerPadding)) {
                when (tabIndex) {
                    0 -> SalaryCalendarTab(
                        activeProfile = activeProfile,
                        year = year,
                        month = month,
                        records = records,
                        monthlyResult = monthlyResult,
                        onChangeMonth = ::shiftMonth,
                        onUpdateRecord = { dateKey, newRec ->
                            val next = LinkedHashMap(records)
                            if (newRec == null) next.remove(dateKey) else next[dateKey] = newRec
                            records = next
                            SalaryStore.saveMonthRecords(ctx, year, month, next)
                        },
                        onGoToSettings = { tabIndex = 2 }
                    )
                    1 -> SalaryReportTab(
                        profile = activeProfile,
                        year = year,
                        month = month,
                        records = records,
                        isPaid = isPaid,
                        onChangeMonth = ::shiftMonth,
                        onTogglePaid = {
                            val pid = activeProfile?.id.orEmpty()
                            if (pid.isNotEmpty()) {
                                isPaid = SalaryStore.toggleMonthPaid(ctx, pid, year, month)
                            }
                        },
                        onOpenPayslip = { res, pLabel ->
                            payslipPayload = res to pLabel
                        },
                        onGoToSettings = { tabIndex = 2 }
                    )
                    else -> SalarySettingsTab(
                        profiles = profiles,
                        activeProfile = activeProfile,
                        year = year,
                        month = month,
                        records = records,
                        onSelectProfile = { id ->
                            activeId = id
                            SalaryStore.saveProfiles(ctx, profiles, id)
                        },
                        onSaveProfile = { updated, isNew ->
                            val nextList = if (isNew) {
                                profiles + updated
                            } else {
                                profiles.map { if (it.id == updated.id) updated else it }
                            }
                            profiles = nextList
                            activeId = updated.id
                            SalaryStore.saveProfiles(ctx, nextList, updated.id)
                        },
                        onDeleteProfile = { delId ->
                            val nextList = profiles.filterNot { it.id == delId }
                            val nextActive = nextList.firstOrNull()?.id.orEmpty()
                            profiles = nextList
                            activeId = nextActive
                            SalaryStore.saveProfiles(ctx, nextList, nextActive)
                        },
                        onUpdateMonthRecords = { nextRecs ->
                            records = nextRecs
                        }
                    )
                }
            }
        }
    }

    payslipPayload?.let { (res, pLabel) ->
        SalaryPayslipDialog(
            result = res,
            periodLabel = pLabel,
            onDismiss = { payslipPayload = null }
        )
    }
}
