package io.github.missingus3r.alphasavings.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemesTest {

    @Test fun blackOnLightWhiteOnDark() {
        assertEquals(Color.Black, onColor(Color(0xFFF2D024)))   // amarillo
        assertEquals(Color.Black, onColor(Color(0xFF3DDC97)))   // verde claro
        assertEquals(Color.White, onColor(Color(0xFF0B4D32)))   // verde oscuro
        assertEquals(Color.White, onColor(Color(0xFF121212)))
    }

    @Test fun everyThemeIsReadable() {
        assertTrue(PALETTES.size >= 15)
        assertEquals(PALETTES.size, PALETTES.map { it.key }.toSet().size)
        for (p in PALETTES) {
            assertTrue("${p.name}: texto/tarjeta", contrast(p.text, p.card) >= 7f)
            assertTrue("${p.name}: texto/fondo", contrast(onColor(p.bg), p.bg) >= 7f)
            assertTrue("${p.name}: letras/acento", contrast(p.onAccent, p.accent) >= 4.5f)
            assertTrue("${p.name}: secundarias", contrast(p.muted, p.card) >= 3f)
            assertTrue("${p.name}: acento como letra", contrast(p.accentText, p.card) >= 3f && contrast(p.accentText, p.bg) >= 3f)
            assertTrue("${p.name}: sube sobre tarjeta", contrast(p.up, p.card) >= 3f)
            assertTrue("${p.name}: baja sobre tarjeta", contrast(p.down, p.card) >= 3f)
            assertTrue("${p.name}: botón Ingresar", contrast(onColor(p.up), p.up) >= 3f)
            assertTrue("${p.name}: botón Sacar", contrast(onColor(p.down), p.down) >= 3f)
        }
    }
}
