package com.accesibilidadydesarrollo.editormaster

import java.text.Normalizer
import java.util.Locale

fun fmt(ms: Long): String {
    val s = maxOf(0L, ms) / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%d:%02d", m, sec)
}

fun fmtP(ms: Long): String {
    val x = maxOf(0L, ms)
    return fmt(x) + "." + ((x % 1000) / 100)
}

fun spoken(ms: Long): String {
    val x = maxOf(0L, ms)
    if (x < 1000) return "$x milisegundos"
    if (x < 60000) {
        return if (x % 1000 == 0L) "${x / 1000} segundos"
        else String.format(Locale.US, "%.3f segundos", x / 1000.0)
    }
    return fmtP(x)
}

fun num(v: Double): String {
    if (v == Math.floor(v) && Math.abs(v) < 1e12) return v.toLong().toString()
    return String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
}

fun norm(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

fun sanitize(n: String): String {
    var r = n.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.')
    if (r.codePointCount(0, r.length) > 80) r = r.substring(0, r.offsetByCodePoints(0, 80))
    return r.trimEnd(' ', '.')
}

fun baseOf(name: String): String = name.substringBeforeLast('.', name)

fun pctFmt(v: Double) = num(v) + " por ciento"
fun secFmt(v: Double) = num(v) + " segundos"
fun dbFmt(v: Double) = num(v) + " decibelios"
fun msFmt(v: Double) = num(v) + " milisegundos"
