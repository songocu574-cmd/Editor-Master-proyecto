package com.accesibilidadydesarrollo.editormaster

import kotlin.math.*

class ParamDef(val k: String, val label: String, val def: Double, val min: Double, val max: Double)
class EffectDef(val id: String, val name: String, val params: List<ParamDef>)
class FxSpec(val id: String, val params: Map<String, Double>)

val EFFECTS = listOf(
    EffectDef("eco", "Eco", listOf(
        ParamDef("delay", "Retardo en milisegundos", 350.0, 20.0, 2000.0),
        ParamDef("fb", "Repeticiones (retroalimentación en porcentaje)", 40.0, 0.0, 90.0),
        ParamDef("mix", "Volumen del eco en porcentaje", 50.0, 0.0, 100.0))),
    EffectDef("reverb", "Reverberación", listOf(
        ParamDef("size", "Tamaño de la sala en porcentaje", 50.0, 0.0, 100.0),
        ParamDef("damp", "Amortiguación de agudos en porcentaje", 40.0, 0.0, 90.0),
        ParamDef("mix", "Cantidad de efecto en porcentaje", 30.0, 0.0, 100.0))),
    EffectDef("chorus", "Coro", listOf(
        ParamDef("base", "Retardo base en milisegundos", 20.0, 5.0, 60.0),
        ParamDef("depth", "Profundidad en milisegundos", 8.0, 1.0, 30.0),
        ParamDef("speed", "Velocidad en hercios", 0.8, 0.1, 5.0),
        ParamDef("mix", "Cantidad de efecto en porcentaje", 50.0, 0.0, 100.0))),
    EffectDef("dist", "Distorsión", listOf(
        ParamDef("drive", "Ganancia de entrada en decibelios", 12.0, 0.0, 40.0),
        ParamDef("level", "Nivel de salida en porcentaje", 60.0, 5.0, 100.0))),
    EffectDef("lowpass", "Filtro pasa-bajos", listOf(
        ParamDef("freq", "Frecuencia de corte en hercios", 3000.0, 100.0, 12000.0))),
    EffectDef("highpass", "Filtro pasa-altos", listOf(
        ParamDef("freq", "Frecuencia de corte en hercios", 300.0, 20.0, 8000.0))),
    EffectDef("gain", "Ganancia de volumen", listOf(
        ParamDef("db", "Cambio de volumen en decibelios", 6.0, -30.0, 30.0))),
    EffectDef("robot", "Robot", listOf(
        ParamDef("freq", "Frecuencia del modulador en hercios", 50.0, 10.0, 500.0),
        ParamDef("mix", "Cantidad de efecto en porcentaje", 100.0, 0.0, 100.0)))
)

val TONO_DEF = EffectDef("tono", "Tono de la voz", listOf(ParamDef("semis", "Cambio de tono en semitonos", 0.0, -12.0, 12.0)))

fun findEffect(id: String): EffectDef? = if (id == "tono") TONO_DEF else EFFECTS.firstOrNull { it.id == id }

fun p(vararg x: Pair<String, Double>): Map<String, Double> = mapOf(*x)

val FX_PRESETS: Map<String, List<Pair<String, Map<String, Double>>>> = mapOf(
    "eco" to listOf(
        "Eco suave" to p("delay" to 250.0, "fb" to 25.0, "mix" to 35.0),
        "Eco de cañón" to p("delay" to 500.0, "fb" to 55.0, "mix" to 55.0),
        "Eco largo de montaña" to p("delay" to 900.0, "fb" to 60.0, "mix" to 50.0),
        "Pasillo largo" to p("delay" to 180.0, "fb" to 65.0, "mix" to 60.0),
        "Instrumentos dobles" to p("delay" to 35.0, "fb" to 0.0, "mix" to 70.0),
        "Doble voz (rebote corto)" to p("delay" to 90.0, "fb" to 10.0, "mix" to 60.0),
        "Voz metálica" to p("delay" to 12.0, "fb" to 75.0, "mix" to 70.0),
        "Robot" to p("delay" to 6.0, "fb" to 80.0, "mix" to 90.0)),
    "reverb" to listOf(
        "Baño pequeño" to p("size" to 15.0, "damp" to 30.0, "mix" to 30.0),
        "Sala de estar" to p("size" to 35.0, "damp" to 40.0, "mix" to 30.0),
        "Auditorio" to p("size" to 65.0, "damp" to 35.0, "mix" to 35.0),
        "Catedral" to p("size" to 95.0, "damp" to 25.0, "mix" to 45.0),
        "Cueva" to p("size" to 85.0, "damp" to 60.0, "mix" to 55.0)),
    "chorus" to listOf(
        "Voz doble suave" to p("base" to 20.0, "depth" to 6.0, "speed" to 0.6, "mix" to 40.0),
        "Coro ancho" to p("base" to 28.0, "depth" to 14.0, "speed" to 0.9, "mix" to 60.0),
        "Vibrato" to p("base" to 10.0, "depth" to 6.0, "speed" to 5.0, "mix" to 100.0),
        "Voz temblorosa" to p("base" to 15.0, "depth" to 10.0, "speed" to 4.0, "mix" to 100.0)),
    "dist" to listOf(
        "Radio sucia" to p("drive" to 8.0, "level" to 70.0),
        "Megáfono" to p("drive" to 16.0, "level" to 60.0),
        "Distorsión fuerte" to p("drive" to 30.0, "level" to 50.0)),
    "lowpass" to listOf(
        "Bajo el agua" to p("freq" to 500.0),
        "Detrás de una pared" to p("freq" to 900.0),
        "Voz apagada" to p("freq" to 2000.0)),
    "highpass" to listOf(
        "Teléfono" to p("freq" to 500.0),
        "Radio pequeña" to p("freq" to 800.0),
        "Voz delgada" to p("freq" to 1500.0)),
    "gain" to listOf(
        "Un poco más fuerte" to p("db" to 3.0),
        "Mucho más fuerte" to p("db" to 9.0),
        "Un poco más suave" to p("db" to -3.0),
        "Susurro" to p("db" to -12.0)),
    "robot" to listOf(
        "Robot clásico" to p("freq" to 50.0, "mix" to 100.0),
        "Dalek" to p("freq" to 30.0, "mix" to 100.0),
        "Insecto" to p("freq" to 150.0, "mix" to 100.0),
        "Robot suave" to p("freq" to 60.0, "mix" to 50.0)),
    "tono" to listOf(
        "Ardilla" to p("semis" to 8.0),
        "Niño" to p("semis" to 4.0),
        "Voz grave" to p("semis" to -4.0),
        "Monstruo" to p("semis" to -8.0),
        "Gigante" to p("semis" to -12.0))
)

val FX_COMBOS: List<Pair<String, List<FxSpec>>> = listOf(
    "Radio antigua" to listOf(FxSpec("highpass", p("freq" to 400.0)), FxSpec("lowpass", p("freq" to 3000.0)), FxSpec("dist", p("drive" to 8.0, "level" to 70.0))),
    "Teléfono" to listOf(FxSpec("highpass", p("freq" to 500.0)), FxSpec("lowpass", p("freq" to 3400.0))),
    "Megáfono de policía" to listOf(FxSpec("highpass", p("freq" to 500.0)), FxSpec("lowpass", p("freq" to 4000.0)), FxSpec("dist", p("drive" to 14.0, "level" to 65.0))),
    "Voz de demonio" to listOf(FxSpec("tono", p("semis" to -6.0)), FxSpec("reverb", p("size" to 60.0, "damp" to 40.0, "mix" to 35.0))),
    "Voz de monstruo" to listOf(FxSpec("tono", p("semis" to -8.0)), FxSpec("dist", p("drive" to 8.0, "level" to 70.0)), FxSpec("reverb", p("size" to 50.0, "damp" to 50.0, "mix" to 30.0))),
    "Fantasma" to listOf(FxSpec("reverb", p("size" to 90.0, "damp" to 30.0, "mix" to 50.0)), FxSpec("chorus", p("base" to 25.0, "depth" to 10.0, "speed" to 0.5, "mix" to 60.0))),
    "Robot de ciencia ficción" to listOf(FxSpec("robot", p("freq" to 60.0, "mix" to 100.0)), FxSpec("eco", p("delay" to 15.0, "fb" to 60.0, "mix" to 50.0))),
    "Bajo el agua" to listOf(FxSpec("lowpass", p("freq" to 500.0)), FxSpec("chorus", p("base" to 20.0, "depth" to 12.0, "speed" to 0.7, "mix" to 60.0))),
    "Voz en una cueva" to listOf(FxSpec("reverb", p("size" to 85.0, "damp" to 60.0, "mix" to 55.0)), FxSpec("eco", p("delay" to 400.0, "fb" to 40.0, "mix" to 35.0)))
)

interface Fx {
    val tail: Long
    fun proc(v: DoubleArray, n: Int)
}

fun normParams(def: EffectDef, raw: Map<String, Double>?): Map<String, Double> {
    val m = HashMap<String, Double>()
    for (pd in def.params) m[pd.k] = (raw?.get(pd.k) ?: pd.def).coerceIn(pd.min, pd.max)
    return m
}

object Fxs {
    fun build(id: String, rate: Int, ch: Int, p: Map<String, Double>): Fx = when (id) {
        "eco" -> eco(rate, ch, p)
        "reverb" -> reverb(rate, ch, p)
        "chorus" -> chorus(rate, ch, p)
        "dist" -> dist(ch, p)
        "lowpass" -> lowpass(rate, ch, p)
        "highpass" -> highpass(rate, ch, p)
        "gain" -> gain(ch, 10.0.pow(p["db"]!! / 20))
        "robot" -> robot(rate, ch, p)
        else -> throw IllegalStateException("Efecto desconocido: $id")
    }

    fun gain(ch: Int, g: Double) = object : Fx {
        override val tail = 0L
        override fun proc(v: DoubleArray, n: Int) { for (j in 0 until n * ch) v[j] *= g }
    }

    private fun eco(rate: Int, ch: Int, p: Map<String, Double>): Fx {
        val dl = max(1, (rate * p["delay"]!! / 1000).toInt())
        val fb = p["fb"]!! / 100
        val mix = p["mix"]!! / 100
        val bufs = Array(ch) { DoubleArray(dl) }
        val pos = IntArray(ch)
        val reps = if (fb > 0) min(60, ceil(ln(0.01) / ln(fb)).toInt()) else 1
        return object : Fx {
            override val tail = min(dl.toLong() * reps, rate * 20L)
            override fun proc(v: DoubleArray, n: Int) {
                val total = n * ch
                for (c in 0 until ch) {
                    val b = bufs[c]
                    var ps = pos[c]
                    var j = c
                    while (j < total) {
                        val x = v[j]
                        val d = b[ps]
                        b[ps] = x + d * fb
                        v[j] = x + d * mix
                        ps++
                        if (ps >= dl) ps = 0
                        j += ch
                    }
                    pos[c] = ps
                }
            }
        }
    }

    private fun reverb(rate: Int, ch: Int, p: Map<String, Double>): Fx {
        val size = p["size"]!! / 100
        val damp = p["damp"]!! / 100
        val mix = p["mix"]!! / 100
        val fb = 0.7 + 0.28 * size
        val scale = rate / 44100.0
        val combLens = intArrayOf(1116, 1188, 1277, 1356)
        val apLens = intArrayOf(556, 441)
        val comb = Array(ch) { c -> Array(4) { k -> DoubleArray(max(2, (combLens[k] * scale).toInt() + c * 23)) } }
        val ci = Array(ch) { IntArray(4) }
        val cf = Array(ch) { DoubleArray(4) }
        val ap = Array(ch) { c -> Array(2) { k -> DoubleArray(max(2, (apLens[k] * scale).toInt() + c * 11)) } }
        val ai = Array(ch) { IntArray(2) }
        val dmpI = 1 - damp
        val mixI = 1 - mix
        val wetG = 2.5 * mix
        return object : Fx {
            override val tail = (rate * (1 + size * 3)).toLong()
            override fun proc(v: DoubleArray, n: Int) {
                val total = n * ch
                for (c in 0 until ch) {
                    var j = c
                    while (j < total) {
                        val x = v[j]
                        val inp = x * 0.04
                        var wet = 0.0
                        for (k in 0 until 4) {
                            val b = comb[c][k]
                            val i = ci[c][k]
                            val o = b[i]
                            val f = o * dmpI + cf[c][k] * damp
                            cf[c][k] = f
                            b[i] = inp + f * fb
                            ci[c][k] = if (i + 1 >= b.size) 0 else i + 1
                            wet += o
                        }
                        var y = wet
                        for (k in 0 until 2) {
                            val b = ap[c][k]
                            val i = ai[c][k]
                            val bo = b[i]
                            val out = bo - y
                            b[i] = y + bo * 0.5
                            ai[c][k] = if (i + 1 >= b.size) 0 else i + 1
                            y = out
                        }
                        v[j] = x * mixI + y * wetG
                        j += ch
                    }
                }
            }
        }
    }

    private fun chorus(rate: Int, ch: Int, p: Map<String, Double>): Fx {
        val base = p["base"]!!
        val depth = p["depth"]!!
        val spd = p["speed"]!!
        val mix = p["mix"]!! / 100
        val size = (rate * (base + depth + 5) / 1000).toInt() + 4
        val bufs = Array(ch) { DoubleArray(size) }
        var w = 0
        var t = 0L
        return object : Fx {
            override val tail = (rate * 0.1).toLong()
            override fun proc(v: DoubleArray, n: Int) {
                for (i in 0 until n) {
                    val d = (base + depth * sin(2 * PI * spd * t / rate)) * rate / 1000
                    t++
                    val rp = w - d
                    val r0 = floor(rp)
                    val f = rp - r0
                    val i0 = Math.floorMod(r0.toLong(), size.toLong()).toInt()
                    val i1 = Math.floorMod(r0.toLong() + 1, size.toLong()).toInt()
                    for (c in 0 until ch) {
                        val j = i * ch + c
                        val b = bufs[c]
                        val x = v[j]
                        b[w] = x
                        val y = b[i0] * (1 - f) + b[i1] * f
                        v[j] = x * (1 - mix) + y * mix
                    }
                    w++
                    if (w >= size) w = 0
                }
            }
        }
    }

    private fun dist(ch: Int, p: Map<String, Double>): Fx {
        val g = 10.0.pow(p["drive"]!! / 20)
        val lvl = p["level"]!! / 100
        return object : Fx {
            override val tail = 0L
            override fun proc(v: DoubleArray, n: Int) {
                for (j in 0 until n * ch) {
                    val x = v[j] / 32768 * g
                    v[j] = (x / (1 + abs(x))) * 32767 * lvl
                }
            }
        }
    }

    private fun lowpass(rate: Int, ch: Int, p: Map<String, Double>): Fx {
        val a = exp(-2 * PI * p["freq"]!! / rate)
        val ai = 1 - a
        val y1 = DoubleArray(ch)
        val y2 = DoubleArray(ch)
        return object : Fx {
            override val tail = 0L
            override fun proc(v: DoubleArray, n: Int) {
                val total = n * ch
                for (c in 0 until ch) {
                    var s1 = y1[c]; var s2 = y2[c]
                    var j = c
                    while (j < total) {
                        s1 = ai * v[j] + a * s1
                        s2 = ai * s1 + a * s2
                        v[j] = s2
                        j += ch
                    }
                    y1[c] = s1; y2[c] = s2
                }
            }
        }
    }

    private fun highpass(rate: Int, ch: Int, p: Map<String, Double>): Fx {
        val a = exp(-2 * PI * p["freq"]!! / rate)
        val ai = 1 - a
        val l1 = DoubleArray(ch)
        val l2 = DoubleArray(ch)
        return object : Fx {
            override val tail = 0L
            override fun proc(v: DoubleArray, n: Int) {
                val total = n * ch
                for (c in 0 until ch) {
                    var s1 = l1[c]; var s2 = l2[c]
                    var j = c
                    while (j < total) {
                        val x = v[j]
                        s1 = ai * x + a * s1
                        val h1 = x - s1
                        s2 = ai * h1 + a * s2
                        v[j] = h1 - s2
                        j += ch
                    }
                    l1[c] = s1; l2[c] = s2
                }
            }
        }
    }

    private fun robot(rate: Int, ch: Int, p: Map<String, Double>): Fx {
        val inc = 2 * PI * p["freq"]!! / rate
        val mix = p["mix"]!! / 100
        var ph = 0.0
        return object : Fx {
            override val tail = 0L
            override fun proc(v: DoubleArray, n: Int) {
                for (i in 0 until n) {
                    val m = sin(ph)
                    ph += inc
                    if (ph > 2 * PI) ph -= 2 * PI
                    for (c in 0 until ch) {
                        val j = i * ch + c
                        val x = v[j]
                        v[j] = x * (1 - mix) + x * m * mix
                    }
                }
            }
        }
    }
}
