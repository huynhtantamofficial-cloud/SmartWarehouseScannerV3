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
import androidx.compose.material.icons.filled.Save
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
    val enabledMap = remember {
        mutableStateMapOf<String, Boolean>().apply {
            AppFeatureSettingsStore.ALL_FEATURES.forEach { f ->
                put(f.id, initial.isEnabled(f.id))
            }
        }
    }
    val nameMap = remember {
        mutableStateMapOf<String, String>().apply {
            AppFeatureSettingsStore.ALL_FEATURES.forEach { f ->
                put(f.id, initial.labelOf(f.id))
            }
        }
    }

    val workFeatures = remember { AppFeatureSettingsStore.ALL_FEATURES.filter { it.isWorkFeature } }
    val personalFeatures = remember { AppFeatureSettingsStore.ALL_FEATURES.filter { !it.isWorkFeature } }
    val allWorkOn = workFeatures.any { enabledMap[it.id] == true }

    fun saveAndClose() {
        AppFeatureSettingsStore.save(
            ctx,
            AppFeatureSettings(
                enabledMap = enabledMap.toMap(),
                nameMap = nameMap.toMap()
            )
        )
        onDismiss()
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1A237E)).padding(horizontal = 10.dp, vertical = 8.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Cài đặt tổng giao diện", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text("Bật/tắt từng mục & đổi tên hiển thị theo ý muốn", color = Color(0xFFC5CAE9), fontSize = 11.sp)
                    }
                    Button(
                        onClick = { saveAndClose() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00E676), contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.Save, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Lưu", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, "Đóng", tint = Color.White)
                    }
                }

                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Nút gạt tổng tắt/bật nhanh toàn bộ tính năng Công ty / Kho
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)),
                        border = BorderStroke(1.dp, Color(0xFFFB8C00)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            Arrangement.SpaceBetween,
                            Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Tất cả tính năng Công ty / Kho", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = Color(0xFFE65100))
                                Text(
                                    "Gạt tắt để ẩn gọn cụm kho (Tìm liệu, Gửi 32, Ký công, TT Liệu, Excel, Lịch sử, 32/ĐA) và dùng app như app cá nhân.",
                                    fontSize = 11.5.sp,
                                    color = Color(0xFF5D4037)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = allWorkOn,
                                onCheckedChange = { turnOn ->
                                    workFeatures.forEach { f -> enabledMap[f.id] = turnOn }
                                }
                            )
                        }
                    }

                    // Nhóm Công ty / Kho
                    Text("🏭 Tính năng Công ty / Kho", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = MaterialTheme.colorScheme.primary)
                    workFeatures.forEach { feat ->
                        FeatureSettingRow(
                            feat = feat,
                            checked = enabledMap[feat.id] == true,
                            customName = nameMap[feat.id] ?: feat.defaultName,
                            onCheckedChange = { enabledMap[feat.id] = it },
                            onNameChange = { nameMap[feat.id] = it }
                        )
                    }

                    HorizontalDivider(Modifier.padding(vertical = 4.dp))

                    // Nhóm Cá nhân
                    Text("👤 Tính năng Cá nhân", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = Color(0xFF4A148C))
                    personalFeatures.forEach { feat ->
                        FeatureSettingRow(
                            feat = feat,
                            checked = enabledMap[feat.id] == true,
                            customName = nameMap[feat.id] ?: feat.defaultName,
                            onCheckedChange = { enabledMap[feat.id] = it },
                            onNameChange = { nameMap[feat.id] = it }
                        )
                    }

                    // Nút khôi phục mặc định
                    OutlinedButton(
                        onClick = {
                            AppFeatureSettingsStore.ALL_FEATURES.forEach { f ->
                                enabledMap[f.id] = f.defaultEnabled
                                nameMap[f.id] = f.defaultName
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Khôi phục tên & trạng thái mặc định", fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun FeatureSettingRow(
    feat: AppFeatureConfig,
    checked: Boolean,
    customName: String,
    onCheckedChange: (Boolean) -> Unit,
    onNameChange: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = customName,
                onValueChange = onNameChange,
                singleLine = true,
                label = { Text("Tên hiển thị (mặc định: ${feat.defaultName})", fontSize = 10.5.sp) },
                modifier = Modifier.weight(1f)
            )
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
