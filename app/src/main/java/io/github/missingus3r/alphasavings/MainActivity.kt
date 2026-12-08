package io.github.missingus3r.alphasavings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import io.github.missingus3r.alphasavings.ui.AhorrosScreen
import io.github.missingus3r.alphasavings.ui.palette

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as App
        setContent {
            var themeKey by remember { mutableStateOf(app.prefs.getString("theme", null)) }
            val p = palette(themeKey)
            val bar = if (p.dark) SystemBarStyle.dark(p.bg.toArgb()) else SystemBarStyle.light(p.bg.toArgb(), p.bg.toArgb())
            SideEffect { enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar) }
            AhorrosScreen(app, p) { key ->
                app.prefs.edit().putString("theme", key).apply()
                themeKey = key
            }
        }
    }
}
