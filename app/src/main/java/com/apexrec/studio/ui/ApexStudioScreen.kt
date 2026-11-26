@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.apexrec.studio.ui

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apexrec.studio.data.AccentOption
import com.apexrec.studio.data.ApexSettings
import com.apexrec.studio.data.AudioMode
import com.apexrec.studio.data.EdgeButtonItem
import com.apexrec.studio.data.ResolutionOption
import com.apexrec.studio.data.VideoCodecOption
import com.apexrec.studio.engine.RecordingState
import com.apexrec.studio.engine.RecordingStateHolder
import java.util.Locale

@Composable
fun ApexStudioScreen(
    settings: ApexSettings,
    recState: RecordingState,
    galleryRefreshTick: Int,
    onUpdateSettings: ((ApexSettings) -> ApexSettings) -> Unit,
    onApplyPreset: (String) -> Unit,
    onStartOrStopRecording: () -> Unit,
    onTogglePause: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestAddQuickTile: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestDndPermission: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onTrashVideo: (Uri) -> Unit,
    onRefreshGallery: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val primary = MaterialTheme.colorScheme.primary
    val bg = MaterialTheme.colorScheme.background

    Scaffold(
        containerColor = bg,
        bottomBar = {
            NavigationBar(
                containerColor = if (settings.pureBlackAmoled) Color.Black else Color(0xFF0E1015),
                tonalElevation = 0.dp
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Dashboard, contentDescription = null) },
                    label = { Text("الاستوديو", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = primary,
                        selectedTextColor = primary,
                        indicatorColor = primary.copy(alpha = 0.14f),
                        unselectedIconColor = Color(0xFF888D98),
                        unselectedTextColor = Color(0xFF888D98)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                    label = { Text("المعرض", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = primary,
                        selectedTextColor = primary,
                        indicatorColor = primary.copy(alpha = 0.14f),
                        unselectedIconColor = Color(0xFF888D98),
                        unselectedTextColor = Color(0xFF888D98)
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                    label = { Text("التخصيص والأدوات", fontSize = 11.sp) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = primary,
                        selectedTextColor = primary,
                        indicatorColor = primary.copy(alpha = 0.14f),
                        unselectedIconColor = Color(0xFF888D98),
                        unselectedTextColor = Color(0xFF888D98)
                    )
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> StudioDeckTab(
                modifier = Modifier.padding(innerPadding),
                settings = settings,
                recState = recState,
                onUpdateSettings = onUpdateSettings,
                onApplyPreset = onApplyPreset,
                onStartOrStopRecording = onStartOrStopRecording,
                onTogglePause = onTogglePause
            )
            1 -> GalleryTab(
                modifier = Modifier.padding(innerPadding),
                refreshTick = galleryRefreshTick,
                onTrashVideo = onTrashVideo,
                onRefresh = onRefreshGallery
            )
            2 -> CustomizationAndToolsTab(
                modifier = Modifier.padding(innerPadding),
                settings = settings,
                onUpdateSettings = onUpdateSettings,
                onRequestOverlayPermission = onRequestOverlayPermission,
                onRequestAddQuickTile = onRequestAddQuickTile,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onRequestDndPermission = onRequestDndPermission,
                onRequestBatteryExemption = onRequestBatteryExemption
            )
        }
    }
}

// =============================================================================
// TAB 1: STUDIO DECK
// =============================================================================
@Composable
private fun StudioDeckTab(
    modifier: Modifier,
    settings: ApexSettings,
    recState: RecordingState,
    onUpdateSettings: ((ApexSettings) -> ApexSettings) -> Unit,
    onApplyPreset: (String) -> Unit,
    onStartOrStopRecording: () -> Unit,
    onTogglePause: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val freeGb = remember(recState.isRecording) { GalleryManager.getFreeStorageGb() }
    val estMinutes = remember(freeGb, settings.effectiveBitrateMbps()) {
        GalleryManager.estimateRecordingMinutes(freeGb, settings.effectiveBitrateMbps())
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand Header + Telemetry Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(primary)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "APEX REC",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.5.sp,
                            color = Color.White
                        )
                    }
                    Text(
                        text = "من تطوير محمد طارق • مجاني 100%",
                        fontSize = 11.sp,
                        color = Color(0xFF8C92A0)
                    )
                }

                // Live Storage & Minutes Pill
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF0E0F14),
                    border = BorderStroke(1.dp, Color(0xFF23262F))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f GB • ~%d د", freeGb, estMinutes),
                            fontSize = 11.sp,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Hero Record / Telemetry Deck
        item {
            StudioCard(
                borderColor = if (recState.isRecording) Color(0xFFFF2A3B) else primary.copy(alpha = 0.45f)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Active Spec Badges
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val modeBadge = if (settings.overdriveMode) "⚡ OVERDRIVE" else settings.resolution.label
                        BadgePill(text = modeBadge, accent = if (settings.overdriveMode) Color(0xFFFFD600) else primary)
                        BadgePill(text = "${settings.effectiveFps()} FPS • ${settings.effectiveBitrateMbps()} Mbps", accent = Color(0xFFA8B0BE))
                        if (recState.isRecording) {
                            BadgePill(
                                text = String.format(Locale.US, "%.1f°C", recState.batteryTempC),
                                accent = if (recState.overheatWarning) Color(0xFFFF2A3B) else Color(0xFF00E676)
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    if (recState.isRecording) {
                        Text(
                            text = RecordingStateHolder.formatDuration(recState.elapsedSeconds),
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            letterSpacing = 2.sp
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "%s • %.1f MB • %s",
                                if (recState.isPaused) "متوقف مؤقتاً" else "جارٍ التسجيل المباشر",
                                recState.estimatedSizeMb,
                                recState.activeResolutionLabel
                            ),
                            fontSize = 12.sp,
                            color = Color(0xFFB5BAC6)
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onTogglePause,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, Color(0xFF353945))
                            ) {
                                Icon(
                                    if (recState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    tint = Color.White
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (recState.isPaused) "استئناف" else "إيقاف مؤقت",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Button(
                                onClick = onStartOrStopRecording,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF2A3B))
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, tint = Color.White)
                                Spacer(Modifier.width(6.dp))
                                Text("إيقاف وحفظ", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Button(
                            onClick = onStartOrStopRecording,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = primary)
                        ) {
                            Icon(
                                Icons.Rounded.FiberManualRecord,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "بدء التسجيل الآن",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black,
                                color = Color.Black
                            )
                        }
                    }
                }
            }
        }

        // Quick One-Tap Presets
        item {
            SectionTitle("بروفايلات بضغطة واحدة", Icons.Rounded.Speed)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PresetChip("ألعاب 120", !settings.overdriveMode && settings.fps == 120, Modifier.weight(1f)) {
                    onApplyPreset("GAMING")
                }
                PresetChip("⚡ فائق", settings.overdriveMode, Modifier.weight(1f)) {
                    onApplyPreset("OVERDRIVE")
                }
                PresetChip("1080p Pro", !settings.overdriveMode && settings.fps == 60 && settings.resolution == ResolutionOption.FHD_1080, Modifier.weight(1f)) {
                    onApplyPreset("STANDARD")
                }
                PresetChip("خفيف", !settings.overdriveMode && settings.resolution == ResolutionOption.HD_720, Modifier.weight(1f)) {
                    onApplyPreset("LITE")
                }
            }
        }

        // Overdrive Mode Hero Toggle
        item {
            StudioCard(
                borderColor = if (settings.overdriveMode) Color(0xFFFFD600) else Color(0xFF23262F)
            ) {
                ToggleRow(
                    icon = Icons.Rounded.Bolt,
                    iconTint = Color(0xFFFFD600),
                    title = "وضع الأداء الفائق (OVERDRIVE)",
                    subtitle = "يفتح الدقة الأصلية + أعلى إطارات 120 FPS + بيتريت 60 Mbps + أولوية المعالج القصوى (قد يرفع الحرارة والمساحة)",
                    checked = settings.overdriveMode,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(overdriveMode = enabled) }
                    }
                )
            }
        }

        // Video Engine Controls
        item {
            SectionTitle("محرك الفيديو", Icons.Rounded.HighQuality)
            Spacer(Modifier.height(8.dp))
            StudioCard {
                Text("الدقة (Resolution)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResolutionOption.entries.forEach { res ->
                        SelectablePill(
                            label = res.label,
                            selected = settings.effectiveResolution() == res,
                            onClick = { onUpdateSettings { it.copy(overdriveMode = false, resolution = res) } }
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("معدل الإطارات (FPS)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 90, 120).forEach { fps ->
                        SelectablePill(
                            label = "$fps FPS",
                            selected = settings.effectiveFps() == fps,
                            onClick = { onUpdateSettings { it.copy(overdriveMode = false, fps = fps) } }
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("جودة البيتريت (Bitrate)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("${settings.effectiveBitrateMbps()} Mbps", fontSize = 13.sp, color = primary, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = settings.effectiveBitrateMbps().toFloat(),
                    onValueChange = { v ->
                        onUpdateSettings { it.copy(overdriveMode = false, bitrateMbps = v.toInt()) }
                    },
                    valueRange = 4f..80f,
                    colors = SliderDefaults.colors(thumbColor = primary, activeTrackColor = primary)
                )

                Spacer(Modifier.height(8.dp))
                Text("الترميز (Codec)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoCodecOption.entries.forEach { codec ->
                        SelectablePill(
                            label = codec.label,
                            selected = settings.codec == codec,
                            onClick = { onUpdateSettings { it.copy(codec = codec) } }
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("العد التنازلي قبل البدء", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 3, 5, 10).forEach { sec ->
                        SelectablePill(
                            label = if (sec == 0) "بدون" else "$sec ث",
                            selected = settings.countdownSeconds == sec,
                            onClick = { onUpdateSettings { it.copy(countdownSeconds = sec) } }
                        )
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = Color(0xFF1F222A))
                    Spacer(Modifier.height(12.dp))
                    ToggleRow(
                        icon = Icons.Rounded.Layers,
                        iconTint = primary,
                        title = "تسجيل تطبيق واحد فقط (Single-App)",
                        subtitle = "يخفي الإشعارات والتنقل بين التطبيقات من الفيديو المسجل",
                        checked = settings.singleAppCapture,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(singleAppCapture = v) } }
                    )
                }
            }
        }

        // Pro Dual Audio Mixer
        item {
            SectionTitle("ميكسر الصوت الاحترافي", Icons.Rounded.GraphicEq)
            Spacer(Modifier.height(8.dp))
            StudioCard {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AudioMode.entries.forEach { mode ->
                        SelectablePill(
                            label = mode.label,
                            selected = settings.audioMode == mode,
                            onClick = { onUpdateSettings { it.copy(audioMode = mode) } }
                        )
                    }
                }

                if (settings.audioMode == AudioMode.INTERNAL || settings.audioMode == AudioMode.BOTH) {
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("صوت النظام واللعبة", fontSize = 12.sp, color = Color.White)
                        Text("${settings.internalVolume}%", fontSize = 12.sp, color = primary, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = settings.internalVolume.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(internalVolume = v.toInt()) } },
                        valueRange = 0f..200f,
                        colors = SliderDefaults.colors(thumbColor = primary, activeTrackColor = primary)
                    )
                }

                if (settings.audioMode == AudioMode.MIC || settings.audioMode == AudioMode.BOTH) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("صوت الميكروفون", fontSize = 12.sp, color = Color.White)
                        Text("${settings.micVolume}%", fontSize = 12.sp, color = primary, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = settings.micVolume.toFloat(),
                        onValueChange = { v -> onUpdateSettings { it.copy(micVolume = v.toInt()) } },
                        valueRange = 0f..200f,
                        colors = SliderDefaults.colors(thumbColor = primary, activeTrackColor = primary)
                    )
                }

                if (settings.audioMode != AudioMode.MUTE) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = Color(0xFF1F222A))
                    Spacer(Modifier.height(10.dp))
                    ToggleRow(
                        icon = Icons.Rounded.VolumeUp,
                        iconTint = primary,
                        title = "صوت ستيريو نقي (Stereo AAC)",
                        subtitle = "فصل القناة اليسرى واليمنى بجودة عالية",
                        checked = settings.stereoAudio,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(stereoAudio = v) } }
                    )
                    Spacer(Modifier.height(10.dp))
                    ToggleRow(
                        icon = Icons.Rounded.Mic,
                        iconTint = primary,
                        title = "تقليل الضوضاء الذكي (Noise Reduction)",
                        subtitle = "عزل التشويش والهواء من الميكروفون مجاناً",
                        checked = settings.noiseReduction,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(noiseReduction = v) } }
                    )
                }
            }
        }
    }
}

// =============================================================================
// TAB 2: GALLERY
// =============================================================================
@Composable
private fun GalleryTab(
    modifier: Modifier,
    refreshTick: Int,
    onTrashVideo: (Uri) -> Unit,
    onRefresh: () -> Unit
) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    var videos by remember { mutableStateOf<List<RecordedVideoItem>>(emptyList()) }

    LaunchedEffect(refreshTick) {
        videos = GalleryManager.loadRecordings(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("استوديو التسجيلات", fontSize = 20.sp, fontWeight = FontWeight.Black, color = Color.White)
                Text("المسار: Movies/ApexRec • ${videos.size} فيديو", fontSize = 11.sp, color = Color(0xFF8C92A0))
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "تحديث", tint = primary)
            }
        }

        if (videos.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        tint = Color(0xFF333742),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("لا توجد تسجيلات بعد", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFFA0A5B1))
                    Text("ابدأ أول تسجيل من تبويب الاستوديو أو القائمة الجانبية", fontSize = 12.sp, color = Color(0xFF6B707D))
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(videos, key = { it.id }) { item ->
                    StudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(primary.copy(alpha = 0.16f))
                                    .clickable { GalleryManager.playVideo(context, item.uri) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = primary, modifier = Modifier.size(28.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.formattedDuration()} • ${item.formattedSize()} • ${item.width}×${item.height} • ${item.formattedDate()}",
                                    fontSize = 11.sp,
                                    color = Color(0xFF9399A8)
                                )
                            }
                            IconButton(onClick = { GalleryManager.shareVideo(context, item.uri) }) {
                                Icon(Icons.Rounded.Share, contentDescription = "مشاركة", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                            IconButton(onClick = { onTrashVideo(item.uri) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "سلة المهملات", tint = Color(0xFFFF5252), modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// TAB 3: CUSTOMIZATION, EDGE PANEL, QUICK TILE, TRIGGERS & THEME
// =============================================================================
@Composable
private fun CustomizationAndToolsTab(
    modifier: Modifier,
    settings: ApexSettings,
    onUpdateSettings: ((ApexSettings) -> ApexSettings) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestAddQuickTile: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestDndPermission: () -> Unit,
    onRequestBatteryExemption: () -> Unit
) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    val hasOverlay = Settings.canDrawOverlays(context)
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val hasDndAccess = nm.isNotificationPolicyAccessGranted

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("التخصيص والأدوات المتقدمة", fontSize = 20.sp, fontWeight = FontWeight.Black, color = Color.White)
            Text("القائمة الجانبية، زر الستارة، الكبسولة، والاختصارات", fontSize = 11.sp, color = Color(0xFF8C92A0))
        }

        // 1. Quick Settings Tile (Notification Shade next to Wi-Fi & Bluetooth)
        item {
            SectionTitle("زر الإعدادات السريعة (الستارة)", Icons.Rounded.Add)
            Spacer(Modifier.height(8.dp))
            StudioCard(borderColor = primary.copy(alpha = 0.5f)) {
                Text(
                    "إضافة زر تسجيل الشاشة في ستارة الإشعارات",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "يضيف زر APEX REC مباشرة جنب الواي فاي والبلوتوث في الستارة العلوية لبدء وإيقاف التسجيل بضغطة واحدة.",
                    fontSize = 12.sp,
                    color = Color(0xFF9EA4B3)
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onRequestAddQuickTile,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = primary)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.Black)
                    Spacer(Modifier.width(6.dp))
                    Text("إضافة الزر إلى الستارة الآن", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 2. Customizable Edge Panel + Dynamic Top Pill (Now Bar style)
        item {
            SectionTitle("القائمة الجانبية والكبسولة العلوية", Icons.Rounded.TouchApp)
            Spacer(Modifier.height(8.dp))
            StudioCard {
                ToggleRow(
                    icon = Icons.Rounded.Layers,
                    iconTint = primary,
                    title = "تفعيل القائمة الجانبية (Edge Panel)",
                    subtitle = "شريط رفيع في جنب الشاشة يشتغل فوق الألعاب والتطبيقات؛ اسحبه لفتح أزرارك المخصصة",
                    checked = settings.edgePanelEnabled,
                    onCheckedChange = { enable ->
                        if (enable && !hasOverlay) {
                            onRequestOverlayPermission()
                        } else {
                            onUpdateSettings { it.copy(edgePanelEnabled = enable) }
                        }
                    }
                )

                Spacer(Modifier.height(12.dp))
                ToggleRow(
                    icon = Icons.Rounded.Timer,
                    iconTint = primary,
                    title = "الكبسولة العلوية (Dynamic Now Pill)",
                    subtitle = "كبسولة مصغرة فوق الشاشة تشبه Now Bar؛ تتمدد بلمسة لبدء التسجيل وتعرض العداد لايف",
                    checked = settings.dynamicPillEnabled,
                    onCheckedChange = { enable ->
                        if (enable && !hasOverlay) {
                            onRequestOverlayPermission()
                        } else {
                            onUpdateSettings { it.copy(dynamicPillEnabled = enable) }
                        }
                    }
                )

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = Color(0xFF1F222A))
                Spacer(Modifier.height(12.dp))

                Text("مكان شريط القائمة الجانبية", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectablePill("الحافة اليمنى", settings.edgeSideRight) {
                        onUpdateSettings { it.copy(edgeSideRight = true) }
                    }
                    SelectablePill("الحافة اليسرى", !settings.edgeSideRight) {
                        onUpdateSettings { it.copy(edgeSideRight = false) }
                    }
                }

                Spacer(Modifier.height(12.dp))
                ToggleRow(
                    icon = Icons.Rounded.VisibilityOff,
                    iconTint = primary,
                    title = "وضع التخفي أثناء التسجيل",
                    subtitle = "يخفي الشريط الجانبي تلقائياً فور بدء التسجيل عشان ما يظهرش في الفيديو",
                    checked = settings.edgeStealthHide,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(edgeStealthHide = v) } }
                )

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("شفافية الشريط الجانبي", fontSize = 12.sp, color = Color.White)
                    Text("${(settings.edgeOpacity * 100).toInt()}%", fontSize = 12.sp, color = primary, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = settings.edgeOpacity,
                    onValueChange = { v -> onUpdateSettings { it.copy(edgeOpacity = v) } },
                    valueRange = 0.25f..1.0f,
                    colors = SliderDefaults.colors(thumbColor = primary, activeTrackColor = primary)
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    "خصّص الأزرار اللي تظهر جوه القائمة الجانبية:",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EdgeButtonItem.entries.forEach { item ->
                        val active = settings.edgeButtons.contains(item.id)
                        FilterChip(
                            selected = active,
                            onClick = {
                                onUpdateSettings { s ->
                                    val next = s.edgeButtons.toMutableSet()
                                    if (active && next.size > 1) {
                                        next.remove(item.id)
                                    } else {
                                        next.add(item.id)
                                    }
                                    s.copy(edgeButtons = next)
                                }
                            },
                            label = { Text("${item.badge} ${item.label}", fontSize = 12.sp) },
                            leadingIcon = if (active) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = primary.copy(alpha = 0.22f),
                                selectedLabelColor = primary,
                                selectedLeadingIconColor = primary,
                                containerColor = Color(0xFF14161D),
                                labelColor = Color(0xFFB0B5C2)
                            ),
                            border = BorderStroke(1.dp, if (active) primary else Color(0xFF292D38))
                        )
                    }
                }
            }
        }

        // 3. Custom Triggers & Shortcuts
        item {
            SectionTitle("مركز الاختصارات والتحكم الحر", Icons.Rounded.Vibration)
            Spacer(Modifier.height(8.dp))
            StudioCard {
                ToggleRow(
                    icon = Icons.Rounded.Vibration,
                    iconTint = primary,
                    title = "هز الهاتف لإيقاف التسجيل",
                    subtitle = "هزة سريعة للموبايل توقف وتحفظ الفيديو فوراً بدون لمس الشاشة",
                    checked = settings.shakeToStop,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(shakeToStop = v) } }
                )
                if (settings.shakeToStop) {
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("حساسية الهزة", fontSize = 12.sp, color = Color(0xFFA0A5B1))
                        Text("${(settings.shakeSensitivity * 100).toInt()}%", fontSize = 12.sp, color = primary)
                    }
                    Slider(
                        value = settings.shakeSensitivity,
                        onValueChange = { v -> onUpdateSettings { it.copy(shakeSensitivity = v) } },
                        valueRange = 0.15f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = primary, activeTrackColor = primary)
                    )
                }

                HorizontalDivider(color = Color(0xFF1F222A), modifier = Modifier.padding(vertical = 10.dp))

                ToggleRow(
                    icon = Icons.Rounded.VolumeUp,
                    iconTint = primary,
                    title = "اختصار (رفع + خفض الصوت معاً)",
                    subtitle = "اضغط على زرارين الصوت سوا لبدء أو إيقاف التسجيل من أي مكان (يتطلب تفعيل خدمة الاختصار المحلية)",
                    checked = settings.volumeComboEnabled,
                    onCheckedChange = { v ->
                        onUpdateSettings { it.copy(volumeComboEnabled = v) }
                        if (v) onOpenAccessibilitySettings()
                    }
                )

                HorizontalDivider(color = Color(0xFF1F222A), modifier = Modifier.padding(vertical = 10.dp))

                ToggleRow(
                    icon = Icons.Rounded.TouchApp,
                    iconTint = primary,
                    title = "التلويح فوق الحساس الأمامي (Wave)",
                    subtitle = "مرّر إيدك بسرعة فوق الكاميرا الأمامية لإيقاف التسجيل",
                    checked = settings.proximityWaveEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(proximityWaveEnabled = v) } }
                )

                HorizontalDivider(color = Color(0xFF1F222A), modifier = Modifier.padding(vertical = 10.dp))

                ToggleRow(
                    icon = Icons.Rounded.VisibilityOff,
                    iconTint = primary,
                    title = "إيقاف التسجيل عند قفل الشاشة",
                    subtitle = "يوقف ويحفظ التسجيل تلقائياً بمجرد الضغط على زر الباور لقفل الموبايل",
                    checked = settings.stopOnScreenOff,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(stopOnScreenOff = v) } }
                )

                HorizontalDivider(color = Color(0xFF1F222A), modifier = Modifier.padding(vertical = 10.dp))

                ToggleRow(
                    icon = Icons.Rounded.NotificationsOff,
                    iconTint = primary,
                    title = "عدم الإزعاج التلقائي (Auto DND)",
                    subtitle = "يعزل الإشعارات والمكالمات أثناء التسجيل ويرجعها تلقائياً عند الإيقاف",
                    checked = settings.autoDnd,
                    onCheckedChange = { v ->
                        if (v && !hasDndAccess) {
                            onRequestDndPermission()
                        } else {
                            onUpdateSettings { it.copy(autoDnd = v) }
                        }
                    }
                )
            }
        }

        // 4. System Integration, Samsung One UI & Theme Customization
        item {
            SectionTitle("تخصيص المظهر وتكامل النظام", Icons.Rounded.Palette)
            Spacer(Modifier.height(8.dp))
            StudioCard {
                ToggleRow(
                    icon = Icons.Rounded.Palette,
                    iconTint = primary,
                    title = "خلفية أسود خالص (Pure Black AMOLED)",
                    subtitle = "أسود #000000 حقيقي بدون رمادي لحماية شاشات AMOLED وتوفير البطارية",
                    checked = settings.pureBlackAmoled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(pureBlackAmoled = v) } }
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Spacer(Modifier.height(10.dp))
                    ToggleRow(
                        icon = Icons.Rounded.Palette,
                        iconTint = primary,
                        title = "ألوان النظام التلقائية (Material You / One UI)",
                        subtitle = "يتجاوب مع ألوان خلفيتك وتخصيصات Theme Park تلقائياً",
                        checked = settings.useDynamicColor,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(useDynamicColor = v) } }
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text("لون التمييز اليدوي", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AccentOption.entries.forEach { opt ->
                        val selected = settings.accentKey == opt.key && !settings.useDynamicColor
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) Color(opt.colorLong) else Color(0xFF262A34),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onUpdateSettings { it.copy(useDynamicColor = false, accentKey = opt.key) }
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(opt.colorLong))
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(opt.label, fontSize = 10.sp, color = Color.White, maxLines = 1)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = Color(0xFF1F222A))
                Spacer(Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onRequestBatteryExemption,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF343846))
                ) {
                    Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = primary)
                    Spacer(Modifier.width(8.dp))
                    Text("استثناء من تحسين البطارية (لمنع التوقف أثناء اللعب)", color = Color.White, fontSize = 12.sp)
                }
            }
        }

        // 5. Developer Signature Card
        item {
            StudioCard(borderColor = primary.copy(alpha = 0.45f)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    BadgePill(text = "APEX REC v1.0.0", accent = primary)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "من تطوير: محمد طارق",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                    Text(
                        text = "Developed by Mohamed Tarek",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "مشروع مجاني ومفتوح المصدر 100% — بدون إعلانات أو علامات مائية",
                        fontSize = 11.sp,
                        color = Color(0xFF8C92A0)
                    )
                }
            }
        }
    }
}

// =============================================================================
// REUSABLE PRO UI COMPONENTS
// =============================================================================
@Composable
private fun StudioCard(
    borderColor: Color = Color(0xFF20232C),
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            content()
        }
    }
}

@Composable
private fun SectionTitle(title: String, icon: ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
    }
}

@Composable
private fun BadgePill(text: String, accent: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun PresetChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) primary.copy(alpha = 0.18f) else Color(0xFF0E1015),
        border = BorderStroke(1.dp, if (selected) primary else Color(0xFF242731))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Black else FontWeight.Medium,
                color = if (selected) primary else Color(0xFFB5BAC6),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SelectablePill(label: String, selected: Boolean, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) primary else Color(0xFF15171F),
        border = BorderStroke(1.dp, if (selected) primary else Color(0xFF292D38))
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.Black else Color(0xFFD0D4DF),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(subtitle, fontSize = 11.sp, color = Color(0xFF8E94A3), lineHeight = 15.sp)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = primary,
                uncheckedThumbColor = Color(0xFF8C92A0),
                uncheckedTrackColor = Color(0xFF1C1F28)
            )
        )
    }
}
