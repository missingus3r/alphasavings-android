package io.github.missingus3r.alphasavings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.missingus3r.alphasavings.logic.Calc
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import io.github.missingus3r.alphasavings.App
import io.github.missingus3r.alphasavings.BuildConfig
import io.github.missingus3r.alphasavings.data.MongoState

/** Ajustes: tema y base de datos (probar la conexión y cambiar la URI). */
@Composable
fun SettingsScreen(app: App, p: Palette, pad: PaddingValues, onTheme: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val state by app.gateway.state.collectAsState()
    var uri by remember { mutableStateOf(app.gateway.uri) }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun run(save: Boolean) {
        busy = true
        result = null
        scope.launch {
            val r = if (save) app.saveUri(uri) else app.testUri(uri)
            result = r.fold(
                { ms -> true to (if (save) "Guardada y conectada" else "Conecta bien") + " · $ms ms" },
                { e -> false to (e.message ?: "no conecta") },
            )
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Tema", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            FlatCard { ThemeGrid(p.key, onTheme) }

            Text("Reparto entre metas", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            FlatCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val snapNow by app.store.snap.collectAsState()
                    val mode = snapNow.config.goalSplit
                    Text("Cómo se usa el saldo disponible (lo que queda después del fondo de emergencia) para las metas",
                        color = p.muted, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Calc.SPLIT_NONE to "Sin reparto", Calc.SPLIT_SEQUENTIAL to "Secuencial", Calc.SPLIT_PERCENT to "Por %").forEach { (key, label) ->
                            val sel = mode == key
                            Text(label, fontSize = 14.sp, color = if (sel) p.onAccent else p.text,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.accent else p.muted.copy(alpha = 0.15f))
                                    .clickable { if (!sel) app.store.saveGoalSplit(key) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                    val help = when (mode) {
                        Calc.SPLIT_SEQUENTIAL -> "El saldo llena la meta #1 hasta su objetivo y lo que sobra pasa a la #2, y así. El orden es el de la lista (se cambia arrastrando)."
                        Calc.SPLIT_PERCENT -> "Cada meta recibe el % que le pongas. Las que no tienen % se reparten en partes iguales lo que falta para llegar a 100."
                        else -> "Cada meta sin % cuenta el saldo entero (de su cuenta o de todas), como antes."
                    }
                    Text(help, color = p.muted, fontSize = 12.sp)
                    if (mode == Calc.SPLIT_PERCENT) {
                        val sum = Calc.assignedPercent(snapNow.goals)
                        if (sum > 100.0001) Text("Los % de las metas suman ${Calc.number(sum)} %: pasan de 100.", color = p.down, fontSize = 12.sp)
                    }
                }
            }

            Text("Acciones en vivo", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            FlatCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    var every by remember { mutableStateOf(app.prefs.getInt("stocksRefreshSec", 60)) }
                    Text("Cada cuánto se actualiza el precio de las acciones con símbolo y cantidad", color = p.muted, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30 to "30 s", 60 to "1 min", 300 to "5 min", 900 to "15 min").forEach { (sec, label) ->
                            val sel = every == sec
                            Text(label, fontSize = 14.sp, color = if (sel) p.onAccent else p.text,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.accent else p.muted.copy(alpha = 0.15f))
                                    .clickable { every = sec; app.prefs.edit().putInt("stocksRefreshSec", sec).apply() }
                                    .padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                    Text("Solo mientras la app está abierta. Farmashop y la bolsa de Montevideo no tienen precio en vivo: se actualizan a mano.",
                        color = p.muted, fontSize = 12.sp)
                }
            }

            Text("Base de datos", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            FlatCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val (ok, text) = when (val s = state) {
                        MongoState.Idle -> null to "Sin conectar todavía"
                        MongoState.Connecting -> null to "Conectando…"
                        is MongoState.Connected -> true to "Conectada (base «ahorros»)"
                        is MongoState.Failed -> false to "Sin conexión: ${s.reason}"
                    }
                    Text(text, color = when (ok) { true -> p.up; false -> p.down; null -> p.muted }, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        uri, { uri = it; result = null }, label = { Text("URI de MongoDB") },
                        visualTransformation = if (show) VisualTransformation.None else MaskPassword,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { show = !show }) { Text(if (show) "Ocultar contraseña" else "Ver contraseña") }
                        if (uri != BuildConfig.MONGO_URI && BuildConfig.MONGO_URI.isNotBlank()) {
                            TextButton(onClick = { uri = BuildConfig.MONGO_URI; result = null }) { Text("La de fábrica") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy && uri.isNotBlank(), onClick = { run(save = false) }) { Text("Probar conexión") }
                        Button(enabled = !busy && uri.isNotBlank(), onClick = { run(save = true) },
                            colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent)) {
                            Text("Guardar y conectar")
                        }
                    }
                    if (busy) Text("Probando…", color = p.muted)
                    result?.let { (good, msg) -> Text(msg, color = if (good) p.up else p.down, fontWeight = FontWeight.Bold) }
                    Text("Se usa siempre la base «ahorros» del cluster, aunque la URI nombre otra. La URI queda solo en este teléfono.",
                        color = p.muted, fontSize = 12.sp)
                }
            }
            Text("Acerca de", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            FlatCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("AlphaSavings", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("Versión ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = p.accentText, fontWeight = FontWeight.Bold)
                    if (BuildConfig.BUILT_BY.isNotEmpty()) {
                        Text("✍️ Compilada por ${BuildConfig.BUILT_BY}", color = p.muted, fontSize = 13.sp)
                    }
                    Text("Parte de AlphaSuite · Tiny Moon Labs", color = p.muted, fontSize = 13.sp)
                }
            }
        }
    }
}

/** Tapa la contraseña de la URI (mongodb+srv://usuario:••••@cluster…) sin cambiar el largo del texto. */
private val MaskPassword = VisualTransformation { text ->
    val s = text.text
    val start = s.indexOf("://").takeIf { it >= 0 }?.let { s.indexOf(':', it + 3) } ?: -1
    val at = s.lastIndexOf('@')
    val masked = if (start in 0 until at) s.substring(0, start + 1) + "•".repeat(at - start - 1) + s.substring(at) else s
    androidx.compose.ui.text.input.TransformedText(androidx.compose.ui.text.AnnotatedString(masked), androidx.compose.ui.text.input.OffsetMapping.Identity)
}
