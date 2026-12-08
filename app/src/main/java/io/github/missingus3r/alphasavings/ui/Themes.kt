package io.github.missingus3r.alphasavings.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/**
 * Las letras sobre un color: negro o blanco, el que más contraste tenga (relación de contraste WCAG).
 * Así cada tema queda legible sin elegir a mano el color del texto.
 */
fun contrast(a: Color, b: Color): Float {
    val x = a.luminance(); val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

fun onColor(c: Color): Color {
    val l = c.luminance()
    val withBlack = (l + 0.05f) / 0.05f
    val withWhite = 1.05f / (l + 0.05f)
    return if (withBlack >= withWhite) Color.Black else Color.White
}

/**
 * Tema de colores planos. Se eligen el fondo, las tarjetas, el acento y los colores de sube/baja; las
 * letras (sobre el fondo y sobre el acento) salen solas en negro o blanco con [onColor].
 */
data class Palette(
    val key: String,
    val name: String,
    val bg: Color,
    val card: Color,
    val accent: Color,
    val up: Color,
    val down: Color,
) {
    val dark get() = bg.luminance() < 0.4f
    /** Letras sobre el fondo y las tarjetas. */
    val text get() = onColor(card)
    /** Letras secundarias: el mismo negro o blanco, más suave. */
    val muted get() = text.copy(alpha = 0.62f).compositeOver(card)
    /** Letras sobre el acento (botones, total, pestaña elegida). */
    val onAccent get() = onColor(accent)
    /**
     * El acento usado como letra (links, «+ Meta», pestaña elegida, %): si no contrasta con las tarjetas
     * (un amarillo sobre crema), pasa a negro o blanco.
     */
    val accentText get() = if (contrast(accent, card) >= 3f && contrast(accent, bg) >= 3f) accent else text

    fun scheme(): ColorScheme {
        val base = if (dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = accentText, onPrimary = onColor(accentText),
            primaryContainer = accent, onPrimaryContainer = onAccent,
            secondary = accent, onSecondary = onAccent,
            secondaryContainer = card, onSecondaryContainer = text,
            background = bg, onBackground = onColor(bg),
            surface = bg, onSurface = onColor(bg),
            surfaceVariant = card, onSurfaceVariant = muted,
            surfaceContainer = card, surfaceContainerLow = card, surfaceContainerHigh = card,
            surfaceContainerHighest = card, surfaceContainerLowest = bg,
            surfaceTint = Color.Transparent,
            outline = muted, outlineVariant = muted.copy(alpha = 0.3f),
            error = down,
        )
    }
}

private fun c(hex: Long) = Color(hex or 0xFF000000)

val PALETTES = listOf(
    // claros
    Palette("claro", "Claro", c(0xF5F5F2), c(0xFFFFFF), c(0x1F8A5B), c(0x1F8A5B), c(0xD64545)),
    Palette("papel", "Papel", c(0xEFEDE6), c(0xFAF9F5), c(0x2457C5), c(0x2E7D32), c(0xC62828)),
    Palette("arena", "Arena", c(0xF3EBDD), c(0xFBF6EE), c(0xC0602A), c(0x4E8B3A), c(0xC0392B)),
    Palette("menta", "Menta", c(0xE3F4EE), c(0xF7FCFA), c(0x0F766E), c(0x0F766E), c(0xD0453F)),
    Palette("cielo", "Cielo", c(0xE6F1FB), c(0xF7FBFF), c(0x1E88E5), c(0x2E7D32), c(0xD84343)),
    Palette("rosa", "Rosa", c(0xFBE9EF), c(0xFFF7FA), c(0xD6336C), c(0x2F855A), c(0xC53030)),
    Palette("limon", "Limón", c(0xF7F6DC), c(0xFFFEF2), c(0xF2D024), c(0x3A7D2C), c(0xC0392B)),
    // oscuros
    Palette("oscuro", "Oscuro", c(0x121212), c(0x1E1E1E), c(0x3DDC97), c(0x3DDC97), c(0xFF6B6B)),
    Palette("grafito", "Grafito", c(0x14171C), c(0x1D2128), c(0xD4A94A), c(0x5BD6A0), c(0xFF7A7A)),
    Palette("noche", "Noche", c(0x0F1A2B), c(0x17263D), c(0x4EA8FF), c(0x5BD6A0), c(0xFF7A7A)),
    Palette("oceano", "Océano", c(0x062A30), c(0x0B3A42), c(0x2EC4B6), c(0x7EE0B0), c(0xFF8A80)),
    Palette("bosque", "Bosque", c(0x102117), c(0x182D20), c(0x8BC34A), c(0x8BC34A), c(0xFF8A65)),
    Palette("lila", "Lila", c(0x1C1530), c(0x2A2145), c(0xB794F6), c(0x7EE0B0), c(0xFF8A9A)),
    Palette("vino", "Vino", c(0x240E16), c(0x351822), c(0xE85D75), c(0x7EE0B0), c(0xFF8A80)),
    Palette("atardecer", "Atardecer", c(0x1F1410), c(0x2D1D16), c(0xFF8A3D), c(0x9BD67E), c(0xFF6B6B)),
    Palette("contraste", "Alto contraste", c(0x000000), c(0x0D0D0D), c(0xFFE600), c(0x00E676), c(0xFF5252)),
    // negro total (OLED): fondo y tarjetas negro puro, letras blancas, tarjetas con borde
    Palette("negro", "Negro total", c(0x000000), c(0x000000), c(0xFFFFFF), c(0x00E676), c(0xFF5252)),
)

fun palette(key: String?) = PALETTES.find { it.key == key } ?: PALETTES.first { it.key == "oscuro" }
