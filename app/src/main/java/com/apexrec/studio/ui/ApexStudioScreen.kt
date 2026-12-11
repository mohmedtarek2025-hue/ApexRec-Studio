@file:OptIn(ExperimentalMaterial3Api::class)

package com.apexrec.studio.ui

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HearingDisabled
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.apexrec.studio.data.AccentOption
import com.apexrec.studio.data.ApexSettings
import com.apexrec.studio.data.AudioMode
import com.apexrec.studio.data.EdgeButtonItem
import com.apexrec.studio.data.ResolutionOption
import com.apexrec.studio.data.VideoCodecOption
import com.apexrec.studio.engine.AudioRoutingHelper
import android.widget.Toast
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import com.apexrec.studio.engine.MediaToolsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.apexrec.studio.engine.RecordingState
import com.apexrec.studio.engine.RecordingStateHolder
import java.util.Locale

// Strictly isolates English/numeric tokens so Arabic RTL never reverses "60 FPS" into "FPS 60"
private fun ltr(text: String): String = "⁦$text⁩"

private fun ResolutionOption.shortLabel(): String = when (this) {
    ResolutionOption.HD_720 -> ltr("720p")
    ResolutionOption.FHD_1080 -> ltr("1080p")
    ResolutionOption.NATIVE -> "الأصلية"
}

private fun VideoCodecOption.shortLabel(): String = when (this) {
    VideoCodecOption.H264 -> ltr("H.264")
    VideoCodecOption.HEVC -> ltr("H.265 (HEVC)")
}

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
    var showVideoSheet by remember { mutableStateOf(false) }
    var showAudioSheet by remember { mutableStateOf(false) }

    val primary = MaterialTheme.colorScheme.primary
    val bg = MaterialTheme.colorScheme.background
    val navBg = if (settings.pureBlackAmoled) Color.Black else Color(0xFF0C0E13)

    Scaffold(
        containerColor = bg,
        bottomBar = {
            Column {
                HorizontalDivider(color = Color(0xFF171922), thickness = 1.dp)
                NavigationBar(
                    containerColor = navBg,
                    tonalElevation = 0.dp
                ) {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Rounded.RadioButtonChecked, contentDescription = null) },
                        label = { Text("التسجيل", fontSize = 11.sp, maxLines = 1) },
                        colors = navItemColors(primary)
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                        label = { Text("المعرض", fontSize = 11.sp, maxLines = 1) },
                        colors = navItemColors(primary)
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                        label = { Text("التخصيص", fontSize = 11.sp, maxLines = 1) },
                        colors = navItemColors(primary)
                    )
                }
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> CleanHomeTab(
                modifier = Modifier.padding(innerPadding),
                settings = settings,
                recState = recState,
                onOpenVideoSheet = { showVideoSheet = true },
                onOpenAudioSheet = { showAudioSheet = true },
                onUpdateSettings = onUpdateSettings,
                onApplyPreset = onApplyPreset,
                onStartOrStopRecording = onStartOrStopRecording,
                onTogglePause = onTogglePause,
                onRequestOverlayPermission = onRequestOverlayPermission,
                onRequestAddQuickTile = onRequestAddQuickTile
            )
            1 -> GalleryTab(
                modifier = Modifier.padding(innerPadding),
                refreshTick = galleryRefreshTick,
                lastSavedUri = recState.lastSavedUri,
                onTrashVideo = onTrashVideo,
                onRefresh = onRefreshGallery
            )
            2 -> CustomizationTab(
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

    // Smooth Modal Bottom Sheet for Video Engine
    if (showVideoSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showVideoSheet = false },
            sheetState = sheetState,
            containerColor = Color(0xFF101218),
            contentColor = Color.White
        ) {
            VideoSettingsSheetContent(
                settings = settings,
                onUpdateSettings = onUpdateSettings,
                onClose = { showVideoSheet = false }
            )
        }
    }

    // Smooth Modal Bottom Sheet for Audio Mixer
    if (showAudioSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAudioSheet = false },
            sheetState = sheetState,
            containerColor = Color(0xFF101218),
            contentColor = Color.White
        ) {
            AudioMixerSheetContent(
                settings = settings,
                onUpdateSettings = onUpdateSettings,
                onClose = { showAudioSheet = false }
            )
        }
    }
}

@Composable
private fun navItemColors(primary: Color) = NavigationBarItemDefaults.colors(
    selectedIconColor = Color.White,
    selectedTextColor = Color.White,
    indicatorColor = primary.copy(alpha = 0.22f),
    unselectedIconColor = Color(0xFF707685),
    unselectedTextColor = Color(0xFF707685)
)

// =============================================================================
// TAB 1: CLEAN, SPACIOUS FLAGSHIP HOME SCREEN (ZERO CLUTTER)
// =============================================================================
@Composable
private fun CleanHomeTab(
    modifier: Modifier,
    settings: ApexSettings,
    recState: RecordingState,
    onOpenVideoSheet: () -> Unit,
    onOpenAudioSheet: () -> Unit,
    onUpdateSettings: ((ApexSettings) -> ApexSettings) -> Unit,
    onApplyPreset: (String) -> Unit,
    onStartOrStopRecording: () -> Unit,
    onTogglePause: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestAddQuickTile: () -> Unit
) {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    val hasOverlay = Settings.canDrawOverlays(context)
    val freeGb = remember(recState.isRecording) { GalleryManager.getFreeStorageGb() }
    val estMinutes = remember(freeGb, settings.effectiveBitrateMbps()) {
        GalleryManager.estimateRecordingMinutes(freeGb, settings.effectiveBitrateMbps())
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Minimal Brand Header (Zero overlapping elements)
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
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(primary)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = ltr("APEX REC"),
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.2.sp,
                            color = Color.White
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "من تطوير محمد طارق",
                        fontSize = 12.sp,
                        color = Color(0xFF7E8596)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xFF141720),
                    border = BorderStroke(1.dp, Color(0xFF232734))
                ) {
                    Text(
                        text = ltr("v2.0 • TURBO"),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFB8BFCE),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // 2. Hero Cinema Shutter Card (Clean Focal Point)
        item {
            val borderCol by animateColorAsState(
                targetValue = if (recState.isRecording) Color(0xFFFF2A3B) else Color(0xFF202430),
                label = "heroBorder"
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, borderCol)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (recState.isRecording) {
                        // Active Live Recording State
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SoftChip(
                                text = if (recState.isPaused) "متوقف مؤقتاً" else "تسجيل مباشر",
                                tint = if (recState.isPaused) Color(0xFFFFC107) else Color(0xFFFF2A3B)
                            )
                            SoftChip(
                                text = ltr(String.format(Locale.US, "%.1f°C", recState.batteryTempC)),
                                tint = if (recState.overheatWarning) Color(0xFFFF2A3B) else Color(0xFF00E676)
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = ltr(RecordingStateHolder.formatDuration(recState.elapsedSeconds)),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White,
                            letterSpacing = 2.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        val limitInfo = if (recState.autoStopTotalSeconds > 0L) {
                            val rem = (recState.autoStopTotalSeconds - recState.elapsedSeconds).coerceAtLeast(0L)
                            "  •  متبقي ${ltr(RecordingStateHolder.formatDuration(rem))}"
                        } else ""
                        Text(
                            text = "${ltr(String.format(Locale.US, "%.1f MB  •  %d FPS", recState.estimatedSizeMb, recState.activeFps))}  •  ${recState.activeAudioLabel}$limitInfo",
                            fontSize = 12.sp,
                            color = Color(0xFF939BAE),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onTogglePause,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, Color(0xFF2E3342))
                            ) {
                                Icon(
                                    if (recState.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (recState.isPaused) "استئناف" else "إيقاف مؤقت",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }

                            Button(
                                onClick = onStartOrStopRecording,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF2A3B))
                            ) {
                                Icon(
                                    Icons.Rounded.Stop,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "إيقاف وحفظ",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        // Idle State — Iconic Circular Cinema Shutter Button
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape)
                                .border(2.dp, primary.copy(alpha = 0.45f), CircleShape)
                                .padding(7.dp)
                                .clip(CircleShape)
                                .background(primary)
                                .clickable(onClick = onStartOrStopRecording),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FiberManualRecord,
                                contentDescription = "بدء التسجيل",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "اضغط لبدء التسجيل",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(Modifier.height(6.dp))

                        // Clean, single-line BiDi-safe specs summary
                        val specLine = buildString {
                            if (settings.overdriveMode) append("⚡ الأداء الفائق  •  ")
                            append(settings.effectiveResolution().shortLabel())
                            append("  •  ")
                            append(ltr("${settings.effectiveFps()} FPS"))
                            append("  •  ")
                            append(ltr("${settings.effectiveBitrateMbps()} Mbps"))
                        }
                        Text(
                            text = specLine,
                            fontSize = 12.sp,
                            color = Color(0xFF9198AA),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(Modifier.height(18.dp))
                        HorizontalDivider(color = Color(0xFF1B1E28))
                        Spacer(Modifier.height(12.dp))

                        // Full-width clean storage strip — NEVER wraps or overlaps
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Storage,
                                    contentDescription = null,
                                    tint = Color(0xFF7D8496),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "المساحة المتاحة",
                                    fontSize = 12.sp,
                                    color = Color(0xFF8C93A4)
                                )
                            }
                            Text(
                                text = "${ltr(String.format(Locale.US, "%.1f GB", freeGb))}  •  ~${ltr("$estMinutes")} دقيقة",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFD6DBE6),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 3. Clean 4-Segment Quick Preset Switcher (Equal Width, Calm White Active State)
        item {
            val activePreset = when {
                settings.overdriveMode -> "OVERDRIVE"
                settings.fps == 120 -> "GAMING"
                settings.resolution == ResolutionOption.HD_720 -> "LITE"
                else -> "STANDARD"
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, Color(0xFF1E212B))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val presets = listOf(
                        "LITE" to "خفيف",
                        "STANDARD" to "متوازن",
                        "GAMING" to "ألعاب",
                        "OVERDRIVE" to "فائق ⚡"
                    )
                    presets.forEach { (id, title) ->
                        val selected = activePreset == id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) Color.White else Color.Transparent)
                                .clickable { onApplyPreset(id) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.Black else Color(0xFF8F96A8),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // 4. Balanced 2x2 Quick Studio Tiles (Replaces the cluttered settings wall!)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StudioTileCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.HighQuality,
                        title = "جودة الفيديو",
                        value = "${settings.effectiveResolution().shortLabel()} • ${ltr("${settings.effectiveFps()} FPS")}",
                        isHighlighted = false,
                        highlightColor = primary,
                        showChevron = true,
                        onClick = onOpenVideoSheet
                    )
                    StudioTileCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.GraphicEq,
                        title = "الصوت والميكسر",
                        value = settings.audioMode.label,
                        isHighlighted = false,
                        highlightColor = primary,
                        showChevron = true,
                        onClick = onOpenAudioSheet
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StudioTileCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.Bolt,
                        title = "الأداء الفائق",
                        value = if (settings.overdriveMode) "مفعّل (أقصى قوة)" else "متوقف",
                        isHighlighted = settings.overdriveMode,
                        highlightColor = Color(0xFFFFC107),
                        showChevron = false,
                        onClick = {
                            onUpdateSettings { it.copy(overdriveMode = !it.overdriveMode) }
                        }
                    )
                    StudioTileCard(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.Layers,
                        title = "القائمة الجانبية",
                        value = if (settings.edgePanelEnabled) "مفعّلة فوق الألعاب" else "متوقفة",
                        isHighlighted = settings.edgePanelEnabled,
                        highlightColor = primary,
                        showChevron = false,
                        onClick = {
                            if (!settings.edgePanelEnabled && !hasOverlay) {
                                onRequestOverlayPermission()
                            } else {
                                onUpdateSettings { it.copy(edgePanelEnabled = !it.edgePanelEnabled) }
                            }
                        }
                    )
                }
            }
        }

        // 5. Compact Quick Settings Tile Card (1-Tap add to Notification Shade)
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(onClick = onRequestAddQuickTile),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, Color(0xFF1E212B))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF181B24)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "زر ستارة الإشعارات السريعة",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                        Text(
                            text = "أضف زر التسجيل جنب الواي فاي والبلوتوث",
                            fontSize = 11.sp,
                            color = Color(0xFF848B9D),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        tint = Color(0xFF6B7285),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioTileCard(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    value: String,
    isHighlighted: Boolean,
    highlightColor: Color,
    showChevron: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (isHighlighted) highlightColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface
    val borderColor = if (isHighlighted) highlightColor.copy(alpha = 0.55f) else Color(0xFF1E212B)
    val iconTint = if (isHighlighted) highlightColor else Color(0xFFD5DAE6)

    Surface(
        modifier = modifier
            .height(106.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isHighlighted) highlightColor.copy(alpha = 0.22f) else Color(0xFF181B24)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
                }
                if (showChevron) {
                    Icon(
                        Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        tint = Color(0xFF5D6475),
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isHighlighted) highlightColor else Color(0xFF343947))
                    )
                }
            }

            Column {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = value,
                    fontSize = 11.sp,
                    color = if (isHighlighted) highlightColor else Color(0xFF8C93A4),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// =============================================================================
// BOTTOM SHEET 1: VIDEO ENGINE SETTINGS (ALL EQUAL-WIDTH SEGMENTS)
// =============================================================================
@Composable
private fun VideoSettingsSheetContent(
    settings: ApexSettings,
    onUpdateSettings: ((ApexSettings) -> ApexSettings) -> Unit,
    onClose: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            text = "إعدادات الفيديو",
            fontSize = 18.sp,
            fontWeight = FontWeight.Black,
            color = Color.White
        )

        // Resolution — 3 equal buttons, never wraps
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("الدقة (Resolution)")
            SegmentedRow(
                options = ResolutionOption.entries.map { it to it.shortLabel() },
                selected = settings.effectiveResolution(),
                onSelect = { res ->
                    onUpdateSettings { it.copy(overdriveMode = false, resolution = res) }
                }
            )
        }

        // FPS — 4 equal buttons with clean numbers (FPS in title so 120 NEVER wraps!)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("معدل الإطارات (${ltr("FPS")})")
            SegmentedRow(
                options = listOf(30, 60, 90, 120).map { it to ltr("$it") },
                selected = settings.effectiveFps(),
                onSelect = { fps ->
                    onUpdateSettings { it.copy(overdriveMode = false, fps = fps) }
                }
            )
        }

        // Bitrate Slider
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SheetLabel("جودة البيتريت (Bitrate)")
                Text(
                    text = ltr("${settings.effectiveBitrateMbps()} Mbps"),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            Slider(
                value = settings.effectiveBitrateMbps().toFloat(),
                onValueChange = { v ->
                    onUpdateSettings { it.copy(overdriveMode = false, bitrateMbps = v.toInt()) }
                },
                valueRange = 4f..80f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = primary,
                    inactiveTrackColor = Color(0xFF232734)
                )
            )
        }

        // Codec — 2 equal buttons
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("ترميز الفيديو (Codec)")
            SegmentedRow(
                options = VideoCodecOption.entries.map { it to it.shortLabel() },
                selected = settings.codec,
                onSelect = { codec -> onUpdateSettings { it.copy(codec = codec) } }
            )
        }

        // Countdown — 4 equal buttons
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("العد التنازلي قبل البدء")
            SegmentedRow(
                options = listOf(0 to "بدون", 3 to "3 ث", 5 to "5 ث", 10 to "10 ث"),
                selected = settings.countdownSeconds,
                onSelect = { sec -> onUpdateSettings { it.copy(countdownSeconds = sec) } }
            )
        }

        // Scheduled Auto-Stop Timer — 100% Native
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("إيقاف تلقائي بعد مدة (التسجيل الموقوت)")
            SegmentedRow(
                options = listOf(0 to "مفتوح", 1 to "1 د", 5 to "5 د", 15 to "15 د", 30 to "30 د"),
                selected = settings.autoStopMinutes,
                onSelect = { mins -> onUpdateSettings { it.copy(autoStopMinutes = mins) } }
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HorizontalDivider(color = Color(0xFF1F232F))
            CleanToggleRow(
                icon = Icons.Rounded.Layers,
                title = "تسجيل تطبيق واحد فقط",
                subtitle = "يخفي الإشعارات والتنقل بين التطبيقات من الفيديو",
                checked = settings.singleAppCapture,
                onCheckedChange = { v -> onUpdateSettings { it.copy(singleAppCapture = v) } }
            )
        }

        Button(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White)
        ) {
            Text("حفظ وإغلاق", color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }
}

// =============================================================================
// BOTTOM SHEET 2: DUAL AUDIO MIXER (BALANCED 2x2 GRID, ZERO ORPHANS)
// =============================================================================
@Composable
private fun AudioMixerSheetContent(
    settings: ApexSettings,
    onUpdateSettings: ((ApexSettings) -> ApexSettings) -> Unit,
    onClose: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "الصوت والميكسر",
            fontSize = 18.sp,
            fontWeight = FontWeight.Black,
            color = Color.White
        )

        // 2x2 Balanced Grid for Audio Source
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("مصدر الصوت")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GridChoiceButton(
                    modifier = Modifier.weight(1f),
                    label = AudioMode.INTERNAL.label,
                    selected = settings.audioMode == AudioMode.INTERNAL,
                    onClick = { onUpdateSettings { it.copy(audioMode = AudioMode.INTERNAL) } }
                )
                GridChoiceButton(
                    modifier = Modifier.weight(1f),
                    label = AudioMode.MIC.label,
                    selected = settings.audioMode == AudioMode.MIC,
                    onClick = { onUpdateSettings { it.copy(audioMode = AudioMode.MIC) } }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GridChoiceButton(
                    modifier = Modifier.weight(1f),
                    label = AudioMode.BOTH.label,
                    selected = settings.audioMode == AudioMode.BOTH,
                    onClick = { onUpdateSettings { it.copy(audioMode = AudioMode.BOTH) } }
                )
                GridChoiceButton(
                    modifier = Modifier.weight(1f),
                    label = AudioMode.MUTE.label,
                    selected = settings.audioMode == AudioMode.MUTE,
                    onClick = { onUpdateSettings { it.copy(audioMode = AudioMode.MUTE) } }
                )
            }
        }

        if (settings.audioMode == AudioMode.INTERNAL || settings.audioMode == AudioMode.BOTH) {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SheetLabel("مستوى صوت النظام واللعبة")
                    Text(ltr("${settings.internalVolume}%"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Slider(
                    value = settings.internalVolume.toFloat(),
                    onValueChange = { v -> onUpdateSettings { it.copy(internalVolume = v.toInt()) } },
                    valueRange = 0f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = primary,
                        inactiveTrackColor = Color(0xFF232734)
                    )
                )
            }
        }

        if (settings.audioMode == AudioMode.MIC || settings.audioMode == AudioMode.BOTH) {
            Column {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SheetLabel("مستوى صوت الميكروفون")
                    Text(ltr("${settings.micVolume}%"), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Slider(
                    value = settings.micVolume.toFloat(),
                    onValueChange = { v -> onUpdateSettings { it.copy(micVolume = v.toInt()) } },
                    valueRange = 0f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = primary,
                        inactiveTrackColor = Color(0xFF232734)
                    )
                )
            }
        }

        if (settings.audioMode == AudioMode.BOTH) {
            val ctx = LocalContext.current
            val headsetConnected = remember { AudioRoutingHelper.isHeadsetConnected(ctx) }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = if (headsetConnected) Color(0xFF0E2419) else Color(0xFF1B1912),
                border = BorderStroke(
                    1.dp,
                    if (headsetConnected) Color(0xFF1F6A44) else Color(0xFF4D3E18)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (headsetConnected) Icons.Rounded.Headphones else Icons.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = if (headsetConnected) Color(0xFF00E676) else Color(0xFFFFC107),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (headsetConnected) {
                            "سماعة متصلة — الصوت معزول طبيعياً بدون أي صدى"
                        } else {
                            "سبيكر الهاتف نشط — محرك منع الصدى DSP جاهز للعزل التلقائي"
                        },
                        fontSize = 11.sp,
                        color = Color(0xFFE6EAF2),
                        lineHeight = 16.sp
                    )
                }
            }

            CleanToggleRow(
                icon = Icons.Rounded.HearingDisabled,
                title = "منع صدى الصوت (${ltr("Anti-Echo DSP")})",
                subtitle = "يعزل صوت السبيكر عن المايك بالهاردوير والسوفتوير لمنع تكرار الصوت",
                checked = settings.echoCancellation,
                onCheckedChange = { v -> onUpdateSettings { it.copy(echoCancellation = v) } }
            )

            CleanToggleRow(
                icon = Icons.Rounded.GraphicEq,
                title = "خفض صوت اللعبة وقت كلامك (${ltr("Smart Ducking")})",
                subtitle = "يوطّي الصوت الداخلي بنعومة أثناء تحدثك ويرجّعه تلقائياً كستوديو بث",
                checked = settings.smartAudioDucking,
                onCheckedChange = { v -> onUpdateSettings { it.copy(smartAudioDucking = v) } }
            )
        }

        if (settings.audioMode != AudioMode.MUTE) {
            HorizontalDivider(color = Color(0xFF1F232F))
            CleanToggleRow(
                icon = Icons.Rounded.VolumeUp,
                title = "صوت ستيريو نقي",
                subtitle = "تسجيل بقناتين ستيريو ${ltr("AAC")} عالية النقاء",
                checked = settings.stereoAudio,
                onCheckedChange = { v -> onUpdateSettings { it.copy(stereoAudio = v) } }
            )
            CleanToggleRow(
                icon = Icons.Rounded.Mic,
                title = "تقليل الضوضاء الذكي",
                subtitle = "عزل التشويش والهواء من الميكروفون مجاناً",
                checked = settings.noiseReduction,
                onCheckedChange = { v -> onUpdateSettings { it.copy(noiseReduction = v) } }
            )
        }

        Button(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White)
        ) {
            Text("تم", color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }
}

// =============================================================================
// TAB 2: PRO GALLERY STUDIO (LOSSLESS TRIM + AUDIO EXTRACTOR + RENAME)
// =============================================================================
@Composable
private fun GalleryTab(
    modifier: Modifier,
    refreshTick: Int,
    lastSavedUri: Uri?,
    onTrashVideo: (Uri) -> Unit,
    onRefresh: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primary = MaterialTheme.colorScheme.primary
    var videos by remember { mutableStateOf<List<RecordedVideoItem>>(emptyList()) }
    var trimTarget by remember { mutableStateOf<RecordedVideoItem?>(null) }
    var renameTarget by remember { mutableStateOf<RecordedVideoItem?>(null) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refreshTick, lastSavedUri) {
        videos = withContext(Dispatchers.IO) { GalleryManager.loadRecordings(context) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("استوديو المعرض", fontSize = 21.sp, fontWeight = FontWeight.Black, color = Color.White)
                Text("${ltr("Movies/ApexRec")}  •  ${videos.size} فيديو", fontSize = 12.sp, color = Color(0xFF7E8596))
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "تحديث", tint = Color.White)
            }
        }

        if (busyMessage != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                shape = RoundedCornerShape(14.dp),
                color = primary.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, primary.copy(alpha = 0.4f))
            ) {
                Text(
                    text = busyMessage ?: "",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        if (videos.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF12151D)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            tint = Color(0xFF4B5161),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("لا توجد تسجيلات بعد", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "اضغط زر التسجيل الأحمر لبدء أول لقطة",
                        fontSize = 12.sp,
                        color = Color(0xFF7E8596)
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(videos, key = { it.id }) { item ->
                    CleanCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(primary.copy(alpha = 0.16f))
                                    .clickable { GalleryManager.playVideo(context, item.uri) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = primary, modifier = Modifier.size(26.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ltr(item.name),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = ltr("${item.formattedDuration()}  •  ${item.formattedSize()}  •  ${item.width}×${item.height}"),
                                    fontSize = 11.sp,
                                    color = Color(0xFF8A91A3),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = Color(0xFF1B1E28))
                        Spacer(Modifier.height(10.dp))

                        // Clean 5-Tool Action Strip (100% Native Offline Tools)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            GalleryToolChip(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Rounded.ContentCut,
                                label = "قص",
                                tint = Color.White
                            ) {
                                if (item.durationMs < 2000L) {
                                    Toast.makeText(context, "الفيديو قصير جداً للقص", Toast.LENGTH_SHORT).show()
                                } else {
                                    trimTarget = item
                                }
                            }
                            GalleryToolChip(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Rounded.MusicNote,
                                label = "صوت",
                                tint = Color(0xFF00E5FF)
                            ) {
                                scope.launch {
                                    busyMessage = "جارٍ استخراج الصوت بصيغة M4A..."
                                    val res = withContext(Dispatchers.IO) {
                                        MediaToolsEngine.extractAudioToM4a(context, item.uri, item.name)
                                    }
                                    busyMessage = null
                                    res.onSuccess {
                                        Toast.makeText(context, "تم استخراج الصوت في Music/ApexRec", Toast.LENGTH_LONG).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "تعذر استخراج الصوت", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                            GalleryToolChip(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Rounded.Edit,
                                label = "اسم",
                                tint = Color(0xFFD0D5E2)
                            ) {
                                renameTarget = item
                            }
                            GalleryToolChip(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Rounded.Share,
                                label = "مشاركة",
                                tint = Color(0xFFD0D5E2)
                            ) {
                                GalleryManager.shareVideo(context, item.uri)
                            }
                            GalleryToolChip(
                                modifier = Modifier.weight(1f),
                                icon = Icons.Rounded.Delete,
                                label = "حذف",
                                tint = Color(0xFFFF5A65)
                            ) {
                                onTrashVideo(item.uri)
                            }
                        }
                    }
                }
            }
        }
    }

    // Lossless Fast Trim Sheet
    trimTarget?.let { target ->
        val totalSec = (target.durationMs / 1000f).coerceAtLeast(2f)
        var range by remember(target.id) { mutableStateOf(0f..totalSec) }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

        ModalBottomSheet(
            onDismissRequest = { trimTarget = null },
            sheetState = sheetState,
            containerColor = Color(0xFF101218),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("قص الفيديو بدون فقد جودة", fontSize = 17.sp, fontWeight = FontWeight.Black, color = Color.White)
                Text(
                    text = ltr(target.name),
                    fontSize = 12.sp,
                    color = Color(0xFF8C93A4),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SoftChip("البداية: ${ltr(RecordingStateHolder.formatDuration(range.start.toLong()))}", primary)
                    SoftChip("النهاية: ${ltr(RecordingStateHolder.formatDuration(range.endInclusive.toLong()))}", Color(0xFF00E5FF))
                }

                RangeSlider(
                    value = range,
                    onValueChange = { next ->
                        if (next.endInclusive - next.start >= 1f) {
                            range = next
                        }
                    },
                    valueRange = 0f..totalSec,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = primary,
                        inactiveTrackColor = Color(0xFF232734)
                    )
                )

                Button(
                    onClick = {
                        val sMs = (range.start * 1000L).toLong()
                        val eMs = (range.endInclusive * 1000L).toLong()
                        trimTarget = null
                        scope.launch {
                            busyMessage = "جارٍ قص الفيديو بسرعة فائقة..."
                            val res = withContext(Dispatchers.IO) {
                                MediaToolsEngine.trimVideoLossless(context, target.uri, sMs, eMs)
                            }
                            busyMessage = null
                            res.onSuccess {
                                Toast.makeText(context, "تم حفظ الفيديو المقصوص في Movies/ApexRec", Toast.LENGTH_LONG).show()
                                onRefresh()
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "فشل قص الفيديو", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White)
                ) {
                    Text("قص وحفظ نسخة جديدة", color = Color.Black, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // Rename Dialog
    renameTarget?.let { target ->
        var text by remember(target.id) { mutableStateOf(target.name.substringBeforeLast(".")) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = Color(0xFF141720),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text("إعادة تسمية الفيديو", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("الاسم الجديد") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosen = text
                        renameTarget = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                MediaToolsEngine.renameVideo(context, target.uri, chosen)
                            }
                            if (ok) {
                                Toast.makeText(context, "تم تغيير الاسم بنجاح", Toast.LENGTH_SHORT).show()
                                onRefresh()
                            } else {
                                Toast.makeText(context, "تعذر تغيير الاسم", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) {
                    Text("حفظ", color = primary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("إلغاء", color = Color(0xFF8C93A4))
                }
            }
        )
    }
}

@Composable
private fun GalleryToolChip(
    modifier: Modifier,
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(11.dp),
        color = Color(0xFF161923),
        border = BorderStroke(1.dp, Color(0xFF232735))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(3.dp))
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = tint,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

// =============================================================================
// TAB 3: CLEAN CUSTOMIZATION, EDGE PANEL, TRIGGERS & DEVELOPER CARD
// =============================================================================
@Composable
private fun CustomizationTab(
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
            .padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("التخصيص والأدوات", fontSize = 21.sp, fontWeight = FontWeight.Black, color = Color.White)
            Text("تحكم كامل في القائمة الجانبية والاختصارات والمظهر", fontSize = 12.sp, color = Color(0xFF7E8596))
        }

        // 1. Edge Panel & Dynamic Pill
        item {
            GroupHeader("القائمة الجانبية والكبسولة")
            Spacer(Modifier.height(8.dp))
            CleanCard {
                CleanToggleRow(
                    icon = Icons.Rounded.Layers,
                    title = "القائمة الجانبية فوق الألعاب",
                    subtitle = "شريط رفيع تسحبه لفتح أزرارك المخصصة في أي وقت",
                    checked = settings.edgePanelEnabled,
                    onCheckedChange = { enable ->
                        if (enable && !hasOverlay) onRequestOverlayPermission()
                        else onUpdateSettings { it.copy(edgePanelEnabled = enable) }
                    }
                )

                HorizontalDivider(color = Color(0xFF1B1E28), modifier = Modifier.padding(vertical = 12.dp))

                CleanToggleRow(
                    icon = Icons.Rounded.Timer,
                    title = "الكبسولة العلوية (${ltr("Now Pill")})",
                    subtitle = "قابلة للسحب لأي مكان على الشاشة — اضغط عليها للتوسيع والتحكم السريع بدون أي تهنيج",
                    checked = settings.dynamicPillEnabled,
                    onCheckedChange = { enable ->
                        if (enable && !hasOverlay) onRequestOverlayPermission()
                        else onUpdateSettings { it.copy(dynamicPillEnabled = enable) }
                    }
                )

                if (settings.dynamicPillEnabled) {
                    Spacer(Modifier.height(10.dp))
                    CleanToggleRow(
                        icon = Icons.Rounded.Bolt,
                        title = "عرض حرارة الجهاز في الكبسولة",
                        subtitle = "يعرض الوقت مع حرارة البطارية لايف أثناء اللعب",
                        checked = settings.pillTelemetryEnabled,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(pillTelemetryEnabled = v) } }
                    )
                    Spacer(Modifier.height(10.dp))
                    CleanToggleRow(
                        icon = Icons.Rounded.VisibilityOff,
                        title = "إخفاء الكبسولة أثناء التسجيل",
                        subtitle = "يخفي الكبسولة تلقائياً فور بدء التسجيل عشان ما تظهرش في الفيديو",
                        checked = settings.pillStealthHide,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(pillStealthHide = v) } }
                    )
                }

                HorizontalDivider(color = Color(0xFF1B1E28), modifier = Modifier.padding(vertical = 12.dp))

                SheetLabel("مكان الشريط الجانبي")
                Spacer(Modifier.height(8.dp))
                SegmentedRow(
                    options = listOf(true to "الحافة اليمنى", false to "الحافة اليسرى"),
                    selected = settings.edgeSideRight,
                    onSelect = { right -> onUpdateSettings { it.copy(edgeSideRight = right) } }
                )

                Spacer(Modifier.height(14.dp))
                CleanToggleRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = "إخفاء الشريط أثناء التسجيل",
                    subtitle = "يختفي تماماً عند بدء التصوير عشان ما يظهرش في الفيديو",
                    checked = settings.edgeStealthHide,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(edgeStealthHide = v) } }
                )

                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("شفافية الشريط", fontSize = 12.sp, color = Color(0xFF9EA5B5))
                    Text(ltr("${(settings.edgeOpacity * 100).toInt()}%"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
                Slider(
                    value = settings.edgeOpacity,
                    onValueChange = { v -> onUpdateSettings { it.copy(edgeOpacity = v) } },
                    valueRange = 0.25f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = primary,
                        inactiveTrackColor = Color(0xFF232734)
                    )
                )

                Spacer(Modifier.height(8.dp))
                SheetLabel("أزرار القائمة الجانبية (اختار اللي يناسبك)")
                Spacer(Modifier.height(8.dp))

                // Clean 2-column balanced grid instead of ragged chips
                val allButtons = EdgeButtonItem.entries
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    allButtons.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { item ->
                                val active = settings.edgeButtons.contains(item.id)
                                EdgePickerTile(
                                    modifier = Modifier.weight(1f),
                                    badge = item.badge,
                                    label = item.label,
                                    selected = active,
                                    onClick = {
                                        onUpdateSettings { s ->
                                            val next = s.edgeButtons.toMutableSet()
                                            if (active && next.size > 1) next.remove(item.id) else next.add(item.id)
                                            s.copy(edgeButtons = next)
                                        }
                                    }
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // 2. Shortcuts & Triggers
        item {
            GroupHeader("الاختصارات والتحكم الذكي")
            Spacer(Modifier.height(8.dp))
            CleanCard {
                CleanToggleRow(
                    icon = Icons.Rounded.Vibration,
                    title = "هز الهاتف لإيقاف التسجيل",
                    subtitle = "هزة سريعة توقف وتحفظ الفيديو فوراً",
                    checked = settings.shakeToStop,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(shakeToStop = v) } }
                )
                if (settings.shakeToStop) {
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("حساسية الهزة", fontSize = 12.sp, color = Color(0xFF8C93A4))
                        Text(ltr("${(settings.shakeSensitivity * 100).toInt()}%"), fontSize = 12.sp, color = Color.White)
                    }
                    Slider(
                        value = settings.shakeSensitivity,
                        onValueChange = { v -> onUpdateSettings { it.copy(shakeSensitivity = v) } },
                        valueRange = 0.15f..1.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = primary,
                            inactiveTrackColor = Color(0xFF232734)
                        )
                    )
                }

                HorizontalDivider(color = Color(0xFF1B1E28), modifier = Modifier.padding(vertical = 12.dp))

                CleanToggleRow(
                    icon = Icons.Rounded.VolumeUp,
                    title = "اختصار زرارين الصوت معاً",
                    subtitle = "اضغط رفع + خفض الصوت سوا لبدء أو إيقاف التسجيل",
                    checked = settings.volumeComboEnabled,
                    onCheckedChange = { v ->
                        onUpdateSettings { it.copy(volumeComboEnabled = v) }
                        if (v) onOpenAccessibilitySettings()
                    }
                )

                HorizontalDivider(color = Color(0xFF1B1E28), modifier = Modifier.padding(vertical = 12.dp))

                CleanToggleRow(
                    icon = Icons.Rounded.TouchApp,
                    title = "التلويح فوق الحساس الأمامي",
                    subtitle = "مرّر إيدك فوق الكاميرا الأمامية لإيقاف التسجيل",
                    checked = settings.proximityWaveEnabled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(proximityWaveEnabled = v) } }
                )

                HorizontalDivider(color = Color(0xFF1B1E28), modifier = Modifier.padding(vertical = 12.dp))

                CleanToggleRow(
                    icon = Icons.Rounded.VisibilityOff,
                    title = "إيقاف التسجيل عند قفل الشاشة",
                    subtitle = "يحفظ الفيديو تلقائياً بمجرد قفل الموبايل",
                    checked = settings.stopOnScreenOff,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(stopOnScreenOff = v) } }
                )

                HorizontalDivider(color = Color(0xFF1B1E28), modifier = Modifier.padding(vertical = 12.dp))

                CleanToggleRow(
                    icon = Icons.Rounded.NotificationsOff,
                    title = "عدم الإزعاج التلقائي",
                    subtitle = "يعزل الإشعارات أثناء التصوير ويرجعها عند الإيقاف",
                    checked = settings.autoDnd,
                    onCheckedChange = { v ->
                        if (v && !hasDndAccess) onRequestDndPermission()
                        else onUpdateSettings { it.copy(autoDnd = v) }
                    }
                )
            }
        }

        // 3. Appearance & System
        item {
            GroupHeader("المظهر والنظام")
            Spacer(Modifier.height(8.dp))
            CleanCard {
                CleanToggleRow(
                    icon = Icons.Rounded.Palette,
                    title = "خلفية أسود خالص (${ltr("AMOLED")})",
                    subtitle = "أسود ${ltr("#000000")} حقيقي مريح للعين وموفر للبطارية",
                    checked = settings.pureBlackAmoled,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(pureBlackAmoled = v) } }
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    HorizontalDivider(color = Color(0xFF1B1E28), modifier = Modifier.padding(vertical = 12.dp))
                    CleanToggleRow(
                        icon = Icons.Rounded.Palette,
                        title = "ألوان النظام (${ltr("One UI / Material You")})",
                        subtitle = "يتجاوب مع ألوان خلفيتك وتخصيصات النظام تلقائياً",
                        checked = settings.useDynamicColor,
                        onCheckedChange = { v -> onUpdateSettings { it.copy(useDynamicColor = v) } }
                    )
                }

                HorizontalDivider(color = Color(0xFF1B1E28), modifier = Modifier.padding(vertical = 12.dp))

                SheetLabel("لون التمييز")
                Spacer(Modifier.height(10.dp))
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
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) Color(0xFF191D28) else Color(0xFF11131A))
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) Color(opt.colorLong) else Color(0xFF1F2330),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    onUpdateSettings { it.copy(useDynamicColor = false, accentKey = opt.key) }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(opt.colorLong))
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = opt.label.substringBefore(" "),
                                fontSize = 11.sp,
                                color = Color.White,
                                maxLines = 1,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRequestAddQuickTile,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF282D3B)),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text("إضافة زر الستارة", color = Color.White, fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onRequestBatteryExemption,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF282D3B)),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("استثناء البطارية", color = Color.White, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }

        // 4. Developer Signature Card
        item {
            CleanCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SoftChip(text = ltr("APEX REC Studio v2.0"), tint = primary)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "من تطوير: محمد طارق",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White
                    )
                    Text(
                        text = ltr("Developed by Mohamed Tarek"),
                        fontSize = 12.sp,
                        color = Color(0xFF9198AA)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "تطبيق مجاني ومفتوح المصدر 100% — بدون إعلانات",
                        fontSize = 11.sp,
                        color = Color(0xFF6B7285),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

// =============================================================================
// REUSABLE CLEAN UI BUILDING BLOCKS
// =============================================================================
@Composable
private fun CleanCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0xFF1D202A))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            content()
        }
    }
}

@Composable
private fun GroupHeader(title: String) {
    Text(
        text = title,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        color = Color(0xFF8F96A8),
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun SheetLabel(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = Color(0xFFD5DAE6)
    )
}

@Composable
private fun SoftChip(text: String, tint: Color) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = tint,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun <T> SegmentedRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF171A24),
        border = BorderStroke(1.dp, Color(0xFF252936))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) Color.White else Color.Transparent)
                        .clickable { onSelect(value) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Color.Black else Color(0xFF99A0B2),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun GridChoiceButton(
    modifier: Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(13.dp),
        color = if (selected) Color.White else Color(0xFF171A24),
        border = BorderStroke(1.dp, if (selected) Color.White else Color(0xFF262B38))
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.Black else Color(0xFFC2C8D6),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EdgePickerTile(
    modifier: Modifier,
    badge: String,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) primary.copy(alpha = 0.16f) else Color(0xFF151822),
        border = BorderStroke(1.dp, if (selected) primary.copy(alpha = 0.6f) else Color(0xFF242836))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = badge,
                fontSize = 12.sp,
                color = if (selected) primary else Color(0xFF7D8496),
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) Color.White else Color(0xFF9EA5B5),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
private fun CleanToggleRow(
    icon: ImageVector,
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
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF171A24)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color(0xFFD0D5E2), modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = Color(0xFF838A9C),
                lineHeight = 15.sp
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = primary,
                uncheckedThumbColor = Color(0xFF8E95A5),
                uncheckedTrackColor = Color(0xFF1D202B),
                uncheckedBorderColor = Color(0xFF2F3444)
            )
        )
    }
}
