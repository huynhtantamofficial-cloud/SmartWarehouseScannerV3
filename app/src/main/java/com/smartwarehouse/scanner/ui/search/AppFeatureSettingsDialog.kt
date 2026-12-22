package com.smartwarehouse.scanner.ui.search

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.AppFeatureConfig
import com.smartwarehouse.scanner.search.AppFeatureSettings
import com.smartwarehouse.scanner.search.AppFeatureSettingsStore

@Composable
fun AppFeatureSettingsDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val initial = remember { AppFeatureSettingsStore.load(ctx) }

    val enabledState = remember {
        mutableStateMapOf<String, Boolean>().apply {
            AppFeatureSettingsStore.ALL_FEATURES.forEach { f ->
                put(f.id, initial.isEnabled(f.id))
            }
        }
    }
    val nameState = remember {
        mutableStateMapOf<String, String>().apply {
            AppFeatureSettingsStore.ALL_FEATURES.forEach { f ->
                put(f.id, initial.nameMap[f.id].orEmpty())
            }
        }
    }

    val personalFeatures = remember { AppFeatureSettingsStore.ALL_FEATURES.filter { !it.isWorkFeature } }
    val workFeatures = remember { AppFeatureSettingsStore.ALL_FEATURES.filter { it.isWorkFeature } }

    fun saveAndClose() {
        val enMap = AppFeatureSettingsStore.ALL_FEATURES.associate { f ->
            f.id to (enabledState[f.id] ?: f.defaultEnabled)
        }
        val nmMap = AppFeatureSettingsStore.ALL_FEATURES.mapNotNull { f ->
            val v = nameState[f.id]?.trim().orEmpty()
            if (v.isNotEmpty() && v != f.defaultName) f.id to v else null
        }.toMap()
        AppFeatureSettingsStore.save(ctx, AppFeatureSettings(enabledMap = enMap, nameMap = nmMap))
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF263238)).padding(horizontal = 12.dp, vertical = 8.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Cài đặt tổng tính năng", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Bật/tắt & đổi tên tất cả mục (kể cả Kế hoạch, Grab)", color = Color(0xFFCFD8DC), fontSize = 11.sp)
                    }
                    Button(
                        onClick = { saveAndClose() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("✓ Lưu", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Nút chọn chế độ nhanh
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(
                            onClick = {
                                workFeatures.forEach { enabledState[it.id] = false }
                                personalFeatures.forEach {
                                    enabledState[it.id] = (it.id != AppFeatureSettingsStore.F_DISCIPLINE)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) {
                            Text("Chỉ Cá nhân", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        FilledTonalButton(
                            onClick = {
                                AppFeatureSettingsStore.ALL_FEATURES.forEach {
                                    enabledState[it.id] = (it.id == AppFeatureSettingsStore.F_GRAB_TIKTOK || it.id == AppFeatureSettingsStore.F_BACKUP)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) {
                            Text("Chỉ Grab", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                AppFeatureSettingsStore.ALL_FEATURES.forEach {
                                    enabledState[it.id] = it.defaultEnabled
                                    nameState[it.id] = ""
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) {
                            Icon(Icons.Default.RestartAlt, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Mặc định", fontSize = 11.sp)
                        }
                    }

                    // Nhóm 1: Tính năng Cá nhân (TẤT CẢ đều có công tắc bật/tắt độc lập)
                    Text("TÍNH NĂNG CÁ NHÂN (Bật/tắt tùy ý)", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = Color(0xFF00695C))
                    personalFeatures.forEach { feat ->
                        FeatureToggleRow(
                            feat = feat,
                            checked = enabledState[feat.id] ?: feat.defaultEnabled,
                            customName = nameState[feat.id].orEmpty(),
                            onCheckedChange = { enabledState[feat.id] = it },
                            onNameChange = { nameState[feat.id] = it }
                        )
                    }

                    HorizontalDivider(Modifier.padding(vertical = 4.dp))

                    // Nhóm 2: Tính năng Công ty / Kho
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("TÍNH NĂNG CÔNG TY / KHO", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = Color(0xFF455A64))
                        TextButton(
                            onClick = {
                                val anyOn = workFeatures.any { enabledState[it.id] == true }
                                workFeatures.forEach { enabledState[it.id] = !anyOn }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(
                                if (workFeatures.any { enabledState[it.id] == true }) "Tắt hết Kho" else "Bật hết Kho",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    workFeatures.forEach { feat ->
                        FeatureToggleRow(
                            feat = feat,
                            checked = enabledState[feat.id] ?: feat.defaultEnabled,
                            customName = nameState[feat.id].orEmpty(),
                            onCheckedChange = { enabledState[feat.id] = it },
                            onNameChange = { nameState[feat.id] = it }
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { saveAndClose() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00695C)),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Text("Lưu cài đặt & Áp dụng ngay", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun FeatureToggleRow(
    feat: AppFeatureConfig,
    checked: Boolean,
    customName: String,
    onCheckedChange: (Boolean) -> Unit,
    onNameChange: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (checked) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(0.7.dp, if (checked) Color(0xFF00897B) else Color.LightGray.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        feat.defaultName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = if (checked) MaterialTheme.colorScheme.onSurface else Color.Gray
                    )
                    Text(
                        if (checked) "Đang hiển thị trên màn hình chính" else "Đang ẩn",
                        fontSize = 10.5.sp,
                        color = if (checked) Color(0xFF2E7D32) else Color.Gray
                    )
                }
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            }
            if (checked) {
                OutlinedTextField(
                    value = customName,
                    onValueChange = onNameChange,
                    singleLine = true,
                    placeholder = { Text("Đổi tên hiển thị (mặc định: ${feat.defaultName})", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
