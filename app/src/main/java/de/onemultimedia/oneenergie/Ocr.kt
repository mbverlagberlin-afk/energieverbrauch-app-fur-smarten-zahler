package de.onemultimedia.oneenergie

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object Ocr {
    /** Erkennt den Zählerstand direkt auf dem Gerät, das Foto wird nirgendwohin geschickt. */
    suspend fun read(ctx: Context, uri: Uri, meter: Meter, last: Double?): Double? {
        val image = withContext(Dispatchers.IO) { InputImage.fromFilePath(ctx, uri) }
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val lines = suspendCancellableCoroutine { c ->
                client.process(image)
                    .addOnSuccessListener { t -> c.resume(t.textBlocks.flatMap { b -> b.lines.map { it.text to (it.boundingBox?.height() ?: 0) } }) }
                    .addOnFailureListener { c.resumeWithException(it) }
            }
            return pick(lines, meter.unit, last)
        } finally { client.close() }
    }

    /**
     * Sucht aus erkannten Zeilen (Text, Zeichenhöhe) den wahrscheinlichsten Zählerstand.
     * Rollenzähler zeigen kein Komma: passt der Wert nicht zum letzten Stand, werden bis zu drei Nachkommastellen probiert.
     */
    fun pick(lines: List<Pair<String, Int>>, unit: String, last: Double?): Double? {
        val found = lines.mapNotNull { (text, h) ->
            val t = text.replace('O', '0').replace('o', '0').replace('I', '1').replace('l', '1').replace('|', '1')
                .replace(Regex("(?i)\\s*(kwh|mwh|m[³3])\\s*$"), "")
            val m = Regex("[0-9][0-9 .,]*[0-9]").find(t.trim()) ?: return@mapNotNull null
            // Seriennummern und Text mit eingestreuten Ziffern fliegen raus.
            if (t.count { it.isLetter() } > 1) return@mapNotNull null
            val s = m.value.replace(" ", "").replace('.', ',')
            val whole = s.substringBeforeLast(',').replace(",", ""); val frac = if (',' in s) s.substringAfterLast(',') else ""
            val digits = whole.length + frac.length
            if (digits !in 4..9) return@mapNotNull null
            Triple("$whole.${frac.ifEmpty { "0" }}".toDouble(), frac.isNotEmpty(), h * minOf(digits, 8))
        }.sortedByDescending { it.third }
        if (found.isEmpty()) return null
        if (last != null) {
            val fits = found.flatMap { (v, comma, _) -> if (comma) listOf(v) else listOf(v, v / 10, v / 100, v / 1000) }
                .filter { it >= last && it <= last * 1.5 + 2000 }
            fits.minByOrNull { it - last }?.let { return it }
        }
        val (v, comma, _) = found.first()
        // Übliche Wasser- und Gaszähler: fünf schwarze Ziffern, danach bis zu drei rote Nachkommastellen.
        return if (!comma && unit == "m³" && v >= 100_000) v / 1000 else v
    }
}
