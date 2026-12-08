package io.github.missingus3r.alphasavings.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/** Temas de colores planos: fondo, tarjeta, texto, acento y los colores de sube/baja. */
data class Palette(
    val key: String,
    val name: String,
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val up: Color,
    val down: Color,
) {
    fun scheme(): ColorScheme {
        val base = if (dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = accent, onPrimary = onAccent,
            primaryContainer = accent, onPrimaryContainer = onAccent,
            secondary = accent, onSecondary = onAccent,
            secondaryContainer = card, onSecondaryContainer = text,
            background = bg, onBackground = text,
            surface = bg, onSurface = text,
            surfaceVariant = card, onSurfaceVariant = muted,
            surfaceContainer = card, surfaceContainerLow = card, surfaceContainerHigh = card,
            surfaceContainerHighest = card, surfaceContainerLowest = bg,
            surfaceTint = Color.Transparent,
            outline = muted, outlineVariant = muted.copy(alpha = 0.3f),
            error = down,
        )
    }
}

val PALETTES = listOf(
    Palette("claro", "Claro", false, Color(0xFFF5F5F2), Color(0xFFFFFFFF), Color(0xFF1B1B1B), Color(0xFF6B6B6B),
        Color(0xFF1F8A5B), Color.White, Color(0xFF1F8A5B), Color(0xFFD64545)),
    Palette("oscuro", "Oscuro", true, Color(0xFF121212), Color(0xFF1E1E1E), Color(0xFFEDEDED), Color(0xFF9A9A9A),
        Color(0xFF3DDC97), Color(0xFF0B2E1F), Color(0xFF3DDC97), Color(0xFFFF6B6B)),
    Palette("noche", "Noche", true, Color(0xFF0F1A2B), Color(0xFF17263D), Color(0xFFE6EEF8), Color(0xFF8DA2BE),
        Color(0xFF4EA8FF), Color(0xFF06223F), Color(0xFF5BD6A0), Color(0xFFFF7A7A)),
    Palette("arena", "Arena", false, Color(0xFFF3EBDD), Color(0xFFFBF6EE), Color(0xFF3A2F25), Color(0xFF85745F),
        Color(0xFFC0602A), Color.White, Color(0xFF4E8B3A), Color(0xFFC0392B)),
    Palette("menta", "Menta", false, Color(0xFFE3F4EE), Color(0xFFF7FCFA), Color(0xFF16352C), Color(0xFF5B7D72),
        Color(0xFF0F766E), Color.White, Color(0xFF0F766E), Color(0xFFD0453F)),
    Palette("lila", "Lila", true, Color(0xFF1C1530), Color(0xFF2A2145), Color(0xFFF0EAFF), Color(0xFFA79BC8),
        Color(0xFFB794F6), Color(0xFF24123F), Color(0xFF7EE0B0), Color(0xFFFF8A9A)),
)

fun palette(key: String?) = PALETTES.find { it.key == key } ?: PALETTES[1]
