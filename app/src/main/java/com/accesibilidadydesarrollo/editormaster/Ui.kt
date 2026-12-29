package com.accesibilidadydesarrollo.editormaster

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

val C_BG = Color(0xFF0E1522)
val C_CARD = Color(0xFF1A2436)
val C_BTN = Color(0xFF2B3A55)
val C_BLUE = Color(0xFF1E6FD9)
val C_PURPLE = Color(0xFF7C4DFF)
val C_GREEN = Color(0xFF2E7D32)
val C_ORANGE = Color(0xFFB85400)
val C_TEAL = Color(0xFF007C89)
val C_RED = Color(0xFF8A2F3A)

object Nav {
    val stack = mutableStateListOf<@Composable () -> Unit>()
    fun push(c: @Composable () -> Unit) { stack.add(c) }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Btn(text: String, modifier: Modifier = Modifier.fillMaxWidth(), color: Color = C_BTN, desc: String? = null,
        onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .padding(2.dp)
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = if (onLong != null) "Acción alternativa: ${desc ?: text}" else null,
                onLongClick = if (onLong != null) ({ Say.vib(); onLong() }) else null,
                onClick = { Say.vib(); onClick() })
            .semantics(mergeDescendants = true) { contentDescription = desc ?: text }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center) }
}

@Composable
fun Lbl(t: String, size: Int = 16) {
    Text(t, color = Color.White, fontSize = size.sp, modifier = Modifier.padding(vertical = 5.dp))
}

@Composable
fun CardBox(border: Color = C_ORANGE, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp)
            .clip(RoundedCornerShape(14.dp)).background(C_CARD)
            .border(2.dp, border, RoundedCornerShape(14.dp)).padding(12.dp),
        content = content)
}

@Composable
fun Field(hint: String, value: String, onChange: (String) -> Unit, singleLine: Boolean = true, numeric: Boolean = false,
          modifier: Modifier = Modifier.fillMaxWidth()) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.semantics { contentDescription = hint }, singleLine = singleLine,
        label = { Text(hint) },
        textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White,
            focusedBorderColor = C_BLUE, unfocusedBorderColor = Color.Gray,
            focusedLabelColor = Color.White, unfocusedLabelColor = Color.LightGray, cursorColor = Color.White))
}

@Composable
fun Spinner(desc: String, names: List<String>, sel: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Btn("$desc: ${names.getOrElse(sel) { "" }}. Toca para elegir") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            names.forEachIndexed { i, n -> DropdownMenuItem(text = { Text(n) }, onClick = { open = false; onPick(i) }) }
        }
    }
}

@Composable
fun Stepper(
    title: String, state: MutableState<Double>, min: () -> Double, max: () -> Double,
    steps: List<Pair<Double, String>>, share: MutableIntState = remember { mutableIntStateOf(0) },
    fmtv: (Double) -> String = ::num, onChange: ((Double) -> Unit)? = null
) {
    fun clampV(v: Double): Double {
        var x = Math.round(v * 10000) / 10000.0
        val hi = max(); val lo = min()
        if (x > hi) x = hi
        if (x < lo) x = lo
        return x
    }
    fun text() = "$title: ${fmtv(state.value)}"
    fun move(dir: Int, mult: Int) {
        val nv = clampV(state.value + dir * steps[share.intValue].first * mult)
        if (nv == state.value) {
            Say.say(if (dir > 0) "$title en el máximo: ${fmtv(state.value)}" else "$title en el mínimo: ${fmtv(state.value)}")
            return
        }
        state.value = nv
        onChange?.invoke(nv)
        Say.say(text())
    }
    Column(Modifier.fillMaxWidth()) {
        Lbl(text(), 17)
        Row(Modifier.fillMaxWidth()) {
            Btn("Disminuir", Modifier.weight(1f), C_BTN, "Disminuir $title. Mantén presionado para mover diez incrementos",
                onLong = { move(-1, 10) }) { move(-1, 1) }
            Btn("Aumentar", Modifier.weight(1f), C_BLUE, "Aumentar $title. Mantén presionado para mover diez incrementos",
                onLong = { move(1, 10) }) { move(1, 1) }
        }
        Btn("Incremento: ${steps[share.intValue].second}. Toca para cambiar", desc = "Cambiar el tamaño del incremento de $title") {
            share.intValue = (share.intValue + 1) % steps.size
            Say.say("Incremento de ${steps[share.intValue].second}")
        }
    }
}

fun autoSteps(mn: Double, mx: Double): List<Pair<Double, String>> {
    val r = mx - mn
    val l = when {
        r <= 10 -> listOf(0.1, 0.5, 1.0)
        r <= 100 -> listOf(1.0, 5.0, 10.0)
        r <= 1000 -> listOf(1.0, 10.0, 50.0, 100.0)
        else -> listOf(10.0, 100.0, 500.0, 1000.0)
    }
    return l.map { it to num(it) }
}

val PCT_STEPS = listOf(1.0 to "1 por ciento", 5.0 to "5 por ciento", 10.0 to "10 por ciento", 25.0 to "25 por ciento")
val SEC_STEPS = listOf(0.1 to "0.1 segundos", 0.5 to "medio segundo", 1.0 to "1 segundo", 5.0 to "5 segundos", 10.0 to "10 segundos", 60.0 to "1 minuto")
val MS_STEPS = listOf(
    1000.0 to "1 segundo", 5000.0 to "5 segundos", 10000.0 to "10 segundos", 15000.0 to "15 segundos",
    20000.0 to "20 segundos", 30000.0 to "30 segundos", 60000.0 to "1 minuto", 600000.0 to "10 minutos",
    1200000.0 to "20 minutos", 1800000.0 to "30 minutos", 2400000.0 to "40 minutos", 3000000.0 to "50 minutos",
    3600000.0 to "60 minutos", 1.0 to "1 milisegundo", 10.0 to "10 milisegundos", 50.0 to "50 milisegundos",
    100.0 to "100 milisegundos", 500.0 to "500 milisegundos")
val SMALL_MS_STEPS = listOf(10.0 to "10 milisegundos", 50.0 to "50 milisegundos", 100.0 to "100 milisegundos",
    500.0 to "500 milisegundos", 1000.0 to "1 segundo")

@Composable
fun ParamSteppers(def: EffectDef, states: Map<String, MutableState<Double>>) {
    for (pd in def.params) {
        CardBox(C_ORANGE) {
            Stepper(pd.label, states[pd.k]!!, { pd.min }, { pd.max }, autoSteps(pd.min, pd.max))
        }
    }
}

@Composable
fun rememberParamStates(def: EffectDef): Map<String, MutableState<Double>> =
    remember(def.id) { def.params.associate { it.k to mutableStateOf(it.def) } }

fun readParams(s: Map<String, MutableState<Double>>): Map<String, Double> = s.mapValues { it.value.value }
fun setParams(s: Map<String, MutableState<Double>>, def: EffectDef, v: Map<String, Double>?) {
    for (pd in def.params) s[pd.k]!!.value = v?.get(pd.k) ?: pd.def
}

@Composable
fun ScreenFrame(title: String, onClose: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val close = { if (Jobs.busy) Say.say("Espera a que termine el proceso en curso") else onClose() }
    BackHandler(onBack = close)
    val frameModifier = if (scroll) Modifier.fillMaxSize().background(C_BG).systemBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp)
        else Modifier.fillMaxSize().background(C_BG).systemBarsPadding().padding(12.dp)
    Column(frameModifier) {
        Text(title, color = Color.White, fontSize = 22.sp, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
        content()
        Btn("Cerrar", color = C_RED) { close() }
    }
}

@Composable
fun FullDialog(title: String, onClose: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(color = C_BG, modifier = Modifier.fillMaxSize()) {
            val m = if (scroll) Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(12.dp)
            else Modifier.fillMaxSize().systemBarsPadding().padding(12.dp)
            Column(m) {
                Text(title, color = Color.White, fontSize = 20.sp, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
                content()
            }
        }
    }
}

@Composable
fun DialogHost() {
    Jobs.current?.let { ui ->
        FullDialog("Progreso", onClose = {}) {
            Lbl(ui.title, 18)
            if (ui.indet) LinearProgressIndicator(Modifier.fillMaxWidth().padding(8.dp))
            else LinearProgressIndicator(progress = { ui.pct / 100f }, modifier = Modifier.fillMaxWidth().padding(8.dp))
            Lbl(ui.label, 15)
            Btn("Cancelar proceso", color = C_RED) { ui.prog?.cancelled = true; Say.say("Cancelando") }
        }
    }
    val r = Dlg.req
    when (r) {
        is FormatReq -> {
            var name by remember(r) { mutableStateOf(r.def) }
            FullDialog("Exportar como", { Dlg.req = null }) {
                Field("Nombre", name, { name = it })
                fun go(ext: String) {
                    var n = sanitize(name).trim()
                    if (n.isEmpty()) n = "editado"
                    Dlg.req = null
                    r.cb(ext, n)
                }
                Btn("M4A (AAC, recomendado)", color = C_BLUE) { go("m4a") }
                Btn("WAV sin compresión") { go("wav") }
                Btn("Cerrar") { Dlg.req = null }
            }
        }
        is TextReq -> {
            var name by remember(r) { mutableStateOf(r.def) }
            FullDialog(r.title, { Dlg.req = null }) {
                Field(r.hint, name, { name = it })
                Btn("Aceptar", color = C_BLUE) {
                    val n = sanitize(name).trim()
                    if (n.isEmpty()) Say.say("Escribe un nombre") else { Dlg.req = null; r.cb(n) }
                }
                Btn("Cerrar") { Dlg.req = null }
            }
        }
        is MsgReq -> FullDialog(r.title, { Dlg.req = null }) {
            Lbl(r.text, 15)
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Btn("Copiar mensaje") {
                val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Editor Master", r.text)); Say.say("Copiado")
            }
            Btn("Cerrar") { Dlg.req = null }
        }
        is ConfirmReq -> FullDialog("Cambios sin guardar", { Dlg.req = null }) {
            Lbl(r.text, 15)
            Btn("Descartar los cambios y continuar", color = C_RED) { Dlg.req = null; r.onDiscard() }
            Btn("Seguir editando") { Dlg.req = null }
        }
        is DoneReq -> {
            val p = r.pub
            val pl = rememberPlayer(p.uri, p.name)
            FullDialog("Exportación terminada: ${p.name}", { Dlg.req = null }) {
                if (r.note != null) Lbl(r.note, 14)
                Lbl("Nombre: ${p.name}\nUbicación: ${p.pathText}", 14)
                PlayerPanel(pl, seekButtons = false)
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Btn("Copiar la ruta") {
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Editor Master", p.pathText)); Say.say("Ruta copiada")
                }
                Btn("Cerrar", color = C_BLUE) { Dlg.req = null }
            }
        }
        else -> {}
    }
}
