package com.smartwarehouse.scanner.ui.search

import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartwarehouse.scanner.search.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal fun loadHeroAvatarBmp(path: String?): ImageBitmap? {
    if (path.isNullOrBlank()) return null
    return runCatching {
        val f = File(path)
        if (!f.exists() || f.length() <= 0L) return null
        BitmapFactory.decodeFile(path)?.asImageBitmap()
    }.getOrNull()
}

@Composable
fun SharedMarvelHeroAvatar(
    avatarPath: String?,
    hero: MarvelHeroTier,
    sizeDp: Dp = 48.dp,
    onClick: (() -> Unit)? = null
) {
    val bmp = remember(avatarPath) { loadHeroAvatarBmp(avatarPath) }
    val heroColor = Color(hero.colorHex)
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(heroColor)
            .border(2.dp, Color(0xFFFFD54F), CircleShape)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = hero.heroName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                hero.shortCode,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = (sizeDp.value * 0.34f).sp
            )
        }
    }
}

@Composable
fun DisciplineRemindersDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val initial = remember { DisciplineReminderManager.load(ctx) }
    var slots by remember { mutableStateOf(initial.slots) }
    var hasPerm by remember { mutableStateOf(DisciplineReminderManager.hasNotificationPermission(ctx)) }
    var msg by remember { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted || DisciplineReminderManager.hasNotificationPermission(ctx)
        msg = if (hasPerm) "✓ Đã cấp quyền thông báo! Bấm Lưu để kích hoạt lịch nhắc."
        else "Chưa cấp quyền thông báo — hãy bật trong Cài đặt ứng dụng của điện thoại."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("🔔 Nhắc Nhở Chủ Động Offline", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF004D40))
                Text("3 mốc nhắc nhẹ tự lặp mỗi ngày — không cần mạng", fontSize = 11.5.sp, color = Color.Gray)
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!hasPerm && Build.VERSION.SDK_INT >= 33) {
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text("Cần cấp quyền Thông báo để nhắc đúng giờ.", fontSize = 11.5.sp, color = Color(0xFFE65100), modifier = Modifier.weight(1f))
                            Button(
                                onClick = { permLauncher.launch("android.permission.POST_NOTIFICATIONS") },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.height(30.dp)
                            ) { Text("Cấp quyền", fontSize = 11.sp) }
                        }
                    }
                }

                slots.forEachIndexed { idx, slot ->
                    var hTxt by remember(slot.id, slot.hour) { mutableStateOf(slot.hour.toString().padStart(2, '0')) }
                    var mTxt by remember(slot.id, slot.minute) { mutableStateOf(slot.minute.toString().padStart(2, '0')) }
                    Card(
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(containerColor = if (slot.enabled) Color(0xFFE0F2F1) else MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(0.8.dp, if (slot.enabled) Color(0xFF00897B) else Color.LightGray),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(slot.label, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF004D40))
                                    Text(slot.body, fontSize = 10.5.sp, color = Color.DarkGray)
                                }
                                Switch(
                                    checked = slot.enabled,
                                    onCheckedChange = { on ->
                                        if (on && !hasPerm && Build.VERSION.SDK_INT >= 33) {
                                            permLauncher.launch("android.permission.POST_NOTIFICATIONS")
                                        }
                                        slots = slots.mapIndexed { i, s -> if (i == idx) s.copy(enabled = on) else s }
                                    }
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Giờ nhắc:", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                OutlinedTextField(
                                    value = hTxt,
                                    onValueChange = { raw ->
                                        val d = raw.filter(Char::isDigit).take(2)
                                        hTxt = d
                                        d.toIntOrNull()?.let { hv ->
                                            slots = slots.mapIndexed { i, s -> if (i == idx) s.copy(hour = hv.coerceIn(0, 23)) else s }
                                        }
                                    },
                                    label = { Text("Giờ", fontSize = 10.sp) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = mTxt,
                                    onValueChange = { raw ->
                                        val d = raw.filter(Char::isDigit).take(2)
                                        mTxt = d
                                        d.toIntOrNull()?.let { mv ->
                                            slots = slots.mapIndexed { i, s -> if (i == idx) s.copy(minute = mv.coerceIn(0, 59)) else s }
                                        }
                                    },
                                    label = { Text("Phút", fontSize = 10.sp) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (!hasPerm && Build.VERSION.SDK_INT >= 33) {
                            permLauncher.launch("android.permission.POST_NOTIFICATIONS")
                        } else {
                            val ok = DisciplineReminderManager.showNotificationNow(
                                ctx,
                                9199,
                                "💎 Đá Thời Gian đã sẵn sàng!",
                                "Thông báo nhắc nhở kỷ luật offline hoạt động tốt trên máy của bạn."
                            )
                            msg = if (ok) "✓ Đã gửi thông báo thử — kéo thanh trạng thái xuống kiểm tra!"
                            else "Không gửi được thông báo — kiểm tra quyền Thông báo của app."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("🔔 Gửi thông báo thử ngay", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                msg?.let { Text(it, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0)) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    DisciplineReminderManager.saveAndScheduleAll(ctx, DisciplineReminderSettings(slots))
                    msg = "✓ Đã lưu & hẹn lịch nhắc tự động!"
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00695C))
            ) { Text("Lưu lịch nhắc") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
}

@Composable
fun PersonalBackupDialog(
    onOpenLegacyWarehouseBackup: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var includeDiaryPhotos by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var lastExportedFile by remember { mutableStateOf<File?>(null) }

    val pickRestoreZip = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            busy = true
            statusMsg = "Đang khôi phục toàn bộ dữ liệu Cá nhân..."
            scope.launch(Dispatchers.IO) {
                val res = PersonalBackupManager.restorePersonalZip(ctx, uri)
                withContext(Dispatchers.Main) {
                    busy = false
                    res.onSuccess { cnt ->
                        statusMsg = "✓ Đã khôi phục thành công $cnt tệp (Kỷ luật, XP Marvel, Ảnh Avatar, Chi tiêu, Nhật ký, Cài đặt)!"
                    }.onFailure { e ->
                        statusMsg = "Lỗi khôi phục ZIP: ${e.message}"
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Column {
                Text("☁️ Sao Lưu & Khôi Phục ZIP", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFE65100))
                Text("Bảo vệ trọn bộ Kỷ luật, 100 cấp Marvel, Chi tiêu & Nhật ký", fontSize = 11.5.sp, color = Color.Gray)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("File ZIP Cá nhân tự động gom đầy đủ:", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFFE65100))
                        Text("• Lịch sử Kỷ luật tất cả các ngày", fontSize = 11.sp)
                        Text("• Điểm XP, Streak, 100 cấp Marvel, 3 Quỹ mục tiêu & Ảnh Avatar", fontSize = 11.sp)
                        Text("• Toàn bộ lịch sử Chi tiêu riêng & Vị trí gần đây", fontSize = 11.sp)
                        Text("• Dữ liệu Nhật ký ảnh, Cài đặt tổng & Lịch nhắc nhở", fontSize = 11.sp)
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeDiaryPhotos, onCheckedChange = { includeDiaryPhotos = it }, enabled = !busy)
                    Text("Kèm luôn ảnh Nhật ký (bỏ tick nếu muốn ZIP siêu nhẹ)", fontSize = 11.5.sp)
                }

                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        statusMsg = "Đang nén dữ liệu vào Download/SmartWarehouseBackup/..."
                        scope.launch(Dispatchers.IO) {
                            val res = PersonalBackupManager.exportPersonalZip(ctx, includeDiaryPhotos)
                            withContext(Dispatchers.Main) {
                                busy = false
                                res.onSuccess { st ->
                                    lastExportedFile = st.cacheFile
                                    val kb = (st.sizeBytes / 1024L).coerceAtLeast(1L)
                                    statusMsg = "✓ Đã sao lưu ${st.filesCount} tệp (${kb} KB):\n${st.publicPath}"
                                }.onFailure { e ->
                                    statusMsg = "Lỗi sao lưu: ${e.message}"
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Backup, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) "Đang xử lý..." else "Xuất file Sao lưu Cá nhân (.zip)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                if (lastExportedFile != null) {
                    Button(
                        enabled = !busy,
                        onClick = { PersonalBackupManager.shareBackupZip(ctx, lastExportedFile!!) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Gửi file ZIP lên Zalo / Drive", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                OutlinedButton(
                    enabled = !busy,
                    onClick = { pickRestoreZip.launch("application/zip") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Khôi phục từ file PersonalBackup (.zip)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                HorizontalDivider()

                TextButton(
                    enabled = !busy,
                    onClick = {
                        onDismiss()
                        onOpenLegacyWarehouseBackup()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("🏭 Mở Sao lưu dữ liệu Kho cũ (AppBackup)", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }

                statusMsg?.let { Text(it, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0)) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text("Đóng") }
        }
    )
}
