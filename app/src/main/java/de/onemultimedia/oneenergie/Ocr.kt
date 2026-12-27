package de.onemultimedia.oneenergie

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

object Ocr {
    /** Ein erkanntes Wort mit seiner Lage im Bild. */
    data class Word(val text: String, val l: Int, val t: Int, val r: Int, val b: Int) {
        val h get() = b - t
        val cy get() = (t + b) / 2
    }

    /** [best] ist nur gesetzt, wenn die Zahl ziemlich sicher der Zählerstand ist. [choices] enthält alle möglichen Zahlen, die beste zuerst. */
    data class Result(val best: Double?, val choices: List<Double>)

    suspend fun read(ctx: Context, uri: Uri, unit: String, last: Double?): Result =
        pick(words(withContext(Dispatchers.IO) { InputImage.fromFilePath(ctx, uri) }), unit, last, framed = false)

    /** Für die eigene Kamera: [photo] enthält nur den Ausschnitt im Rahmen. */
    suspend fun read(photo: Bitmap, unit: String, last: Double?): Result = pick(words(InputImage.fromBitmap(photo, 0)), unit, last, framed = true)

    /** Text einer Seite, Zeile für Zeile wie im Dokument. Für Abrechnungen. */
    suspend fun page(image: InputImage): String {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            return suspendCancellableCoroutine { c ->
                client.process(image).addOnSuccessListener { t ->
                    val lines = t.textBlocks.flatMap { it.lines }
                    // Schief fotografiert: Die mittlere Neigung der längeren Zeilen herausrechnen, sonst rutschen Beträge in die Nachbarzeile.
                    val tilt = lines.mapNotNull { l -> l.cornerPoints?.let { p -> (p[1].x - p[0].x).takeIf { it > 3 * abs(p[3].y - p[0].y) }?.let { (p[1].y - p[0].y).toDouble() / it } } }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
                    c.resume(rows(lines.flatMap { it.elements }.mapNotNull { e -> e.boundingBox?.let { Word(e.text, it.left, it.top, it.right, it.bottom) } }, tilt))
                }.addOnFailureListener { c.resumeWithException(it) }
            }
        } finally { client.close() }
    }

    /** Fasst Wörter auf gleicher Höhe zu einer Zeile zusammen, auch wenn sie in verschiedenen Spalten stehen. */
    internal fun rows(words: List<Word>, tilt: Double = 0.0): String {
        class Row(var y: Double, val words: MutableList<Word>)
        val rows = ArrayList<Row>()
        for (w in words.sortedBy { it.cy - tilt * (it.l + it.r) / 2 }) {
            val y = w.cy - tilt * (w.l + w.r) / 2
            val r = rows.lastOrNull()?.takeIf { y - it.y < minOf(w.h, it.words.last().h) * .6 }
            if (r == null) rows += Row(y, mutableListOf(w)) else { r.words += w; r.y += (y - r.y) / r.words.size }
        }
        return rows.joinToString("\n") { r -> r.words.sortedBy { it.l }.joinToString(" ") { it.text }.replace(Regex("(?<=\\d[.,]) (?=\\d)"), "") }
    }

    /** Erkennt Text direkt auf dem Gerät, das Foto wird nirgendwohin geschickt. */
    private suspend fun words(image: InputImage): List<Word> {
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            return suspendCancellableCoroutine { c ->
                client.process(image)
                    .addOnSuccessListener { t ->
                        c.resume(t.textBlocks.flatMap { it.lines }.flatMap { it.elements }.mapNotNull { e -> e.boundingBox?.let { Word(e.text, it.left, it.top, it.right, it.bottom) } })
                    }
                    .addOnFailureListener { c.resumeWithException(it) }
            }
        } finally { client.close() }
    }

    private val unitWord = Regex("(?i)(kwh|mwh|m[³3])[.,]?")
    private val unitEnd = Regex("(?i)(?<=\\d)(kwh|mwh|m[³3])$")
    /** Kennzahlen wie 1.8.0 auf digitalen Zählern, auch Datumsangaben. */
    private val code = Regex("(\\d-\\d:)?\\d{1,2}[.:]\\d{1,2}[.:]\\d{1,2}(\\*\\d+)?")
    private val serialWord = Regex("(?i)(zähler|zaehler|geräte|serien|eigentums|fabrik|ident)?-?(nr|no|n[°º]|nummer|s/n|sn|serial|ident|id)[.:]*")
    /** Herstellerkürzel in Zählernummern, zum Beispiel 1 ESY 1160 0000. */
    private val maker = Regex("\\d{0,2}[A-Z]{3}\\d{0,3}")
    private val digitLike = Regex("[0-9OoIl|.,]+")

    private class Part(val text: String, val w: Word, val unit: Boolean)
    private class Found(val value: Double, val score: Int)

    /**
     * Sucht den Zählerstand und lässt Zählernummer, Kennzahlen und technische Angaben möglichst links liegen.
     * Rollenzähler zeigen kein Komma: passt der Wert nicht zum letzten Stand, werden Nachkommastellen probiert.
     */
    fun pick(words: List<Word>, unit: String, last: Double?, framed: Boolean = false): Result {
        val parts = ArrayList<Part>(); val others = ArrayList<Word>()
        for (w in words) {
            val s = w.text.trim().trim(',', '.', ':', '-', '|')
            val bare = s.replace(unitEnd, "")
            val number = !code.matches(s) && digitLike.matches(bare) && (bare.any { it.isDigit() } || bare == "O" || bare == "o")
            if (number) parts += Part(bare.replace('O', '0').replace('o', '0').replace('I', '1').replace('l', '1').replace('|', '1'), w, bare != s) else others += w
        }
        // Rollenzähler werden oft als einzelne Ziffern erkannt, deshalb gleich hohe Nachbarn verbinden.
        val rows = ArrayList<MutableList<Part>>()
        for (p in parts.sortedBy { it.w.l }) {
            val row = rows.firstOrNull { r ->
                val e = r.last(); val small = minOf(e.w.h, p.w.h)
                !e.unit && abs(e.w.cy - p.w.cy) < small * .5 && maxOf(e.w.h, p.w.h) < small * 1.6 && p.w.l - e.w.r < small * 1.5
            }
            if (row != null) row += p else rows += mutableListOf(p)
        }
        val tallest = rows.maxOfOrNull { r -> r.maxOf { it.w.h } }?.coerceAtLeast(1) ?: return Result(null, emptyList())
        val found = rows.mapNotNull { row ->
            val s = row.joinToString("") { it.text }.replace('.', ',').trim(',')
            val whole = s.substringBeforeLast(',').replace(",", ""); val frac = if (',' in s) s.substringAfterLast(',') else ""
            val n = whole.length + frac.length
            val box = Word("", row.minOf { it.w.l }, row.minOf { it.w.t }, row.maxOf { it.w.r }, row.maxOf { it.w.b })
            val h = box.h.coerceAtLeast(1)
            val beside = others.filter { abs(it.cy - box.cy) < h * .7 && maxOf(it.l - box.r, box.l - it.r) < h * 4 }
            val under = others.filter { it.r > box.l && it.l < box.r && maxOf(it.t - box.b, box.t - it.b) in -h / 2..h * 3 / 2 }
            val unitBeside = row.any { it.unit } || beside.any { unitWord.matches(it.text) && it.l >= box.l }
            if (n > 9 || n < if (unitBeside) 1 else 4) return@mapNotNull null

            var score = 100 * h / tallest
            if (n in 5..(if (unit == "m³") 8 else 7)) score += 20
            if (unit != "m³" && frac.isEmpty() && n >= 8) score -= 80
            if (n == 9) score -= 40
            if (unitBeside) score += 40 else if (under.any { unitWord.matches(it.text) }) score += 15
            if (frac.isNotEmpty()) score += 25
            if (whole.length > 1 && whole.startsWith("0")) score += 15
            if (frac.isEmpty() && n == 4 && (whole.startsWith("19") || whole.startsWith("20"))) score -= 60
            val words = beside.map { it.text.trim() }.filter { w -> !unitWord.matches(w) && !code.matches(w.trim('.', ':')) && w.count { it.isLetter() } > 1 }
            if (words.any { serialWord.matches(it) || maker.matches(it) }) score -= 80 else score -= minOf(words.size, 2) * 20
            if (beside.any { it.text.trim() == "1.8.0" || it.text.endsWith(":1.8.0") }) score += 30

            val v = "${whole.ifEmpty { "0" }}.${frac.ifEmpty { "0" }}".toDouble()
            // Übliche Wasser- und Gaszähler: fünf schwarze Ziffern, danach bis zu drei rote Nachkommastellen.
            var value = if (frac.isEmpty() && unit == "m³" && n in 6..8) v / Math.pow(10.0, n - 5.0) else v
            if (last != null) {
                val spare = when (unit) { "kWh" -> 2000.0; "m³" -> 500.0; else -> 50.0 }
                val scaled = if (frac.isNotEmpty()) listOf(v) else if (unit == "kWh") listOf(v, v / 10) else listOf(v, v / 10, v / 100, v / 1000)
                val fit = scaled.filter { it >= last && it <= last * 1.5 + spare }.minOrNull()
                if (fit != null) { value = fit; score += 60 } else score -= 20
            }
            Found(value, score)
        }.sortedByDescending { it.score }
        return Result(found.firstOrNull()?.takeIf { it.score >= if (framed) 30 else 70 }?.value, found.map { it.value }.distinct().take(5))
    }
}
