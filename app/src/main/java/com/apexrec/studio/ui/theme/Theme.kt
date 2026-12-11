package com.apexrec.studio.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.apexrec.studio.data.ApexSettings

@Composable
fun ApexRecTheme(
    settings: ApexSettings,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val accent = Color(settings.accentColorLong())
    val bgColor = if (settings.pureBlackAmoled) Color.Black else Color(0xFF0A0B0F)
    val surfaceColor = if (settings.pureBlackAmoled) Color(0xFF0E1015) else Color(0xFF14171F)

    val colorScheme = if (settings.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context).copy(
            background = bgColor,
            surface = surfaceColor
        )
    } else {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.White,
            secondary = accent,
            background = bgColor,
            surface = surfaceColor,
            surfaceVariant = Color(0xFF171922),
            onBackground = Color(0xFFF4F6FA),
            onSurface = Color(0xFFF4F6FA),
            onSurfaceVariant = Color(0xFF8E95A5),
            outline = Color(0xFF20232E)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
