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
    val bgColor = if (settings.pureBlackAmoled) Color.Black else Color(0xFF0B0C10)
    val surfaceColor = if (settings.pureBlackAmoled) Color(0xFF0A0A0D) else Color(0xFF13151B)

    val colorScheme = if (settings.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(context).copy(
            background = bgColor,
            surface = surfaceColor
        )
    } else {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.Black,
            secondary = accent,
            background = bgColor,
            surface = surfaceColor,
            surfaceVariant = Color(0xFF14151A),
            onBackground = Color.White,
            onSurface = Color.White,
            onSurfaceVariant = Color(0xFFA0A5B1),
            outline = Color(0xFF24262E)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
