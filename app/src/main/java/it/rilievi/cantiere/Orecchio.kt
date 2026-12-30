package it.rilievi.cantiere

import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.SpeakerModel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Lascia passare le frequenze della voce: taglia i rombi sotto 120 Hz e i fischi sopra 6800 Hz. */
class FiltroVoce(hz: Int) {
    private class Cella(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        fun passa(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }
    }

    private fun cella(alto: Boolean, f: Double, q: Double, hz: Int): Cella {
        val w = 2 * PI * f / hz; val c = cos(w); val a = sin(w) / (2 * q); val n = 1 + a
        val k = if (alto) (1 + c) / 2 else (1 - c) / 2
        return Cella(k / n, (if (alto) -2 * k else 2 * k) / n, k / n, -2 * c / n, (1 - a) / n)
    }

    private val celle = listOf(cella(true, 120.0, 0.541, hz), cella(true, 120.0, 1.307, hz), cella(false, 6800.0, 0.707, hz))

    fun applica(b: ShortArray, n: Int) {
        for (i in 0 until n) {
            var x = b[i].toDouble()
            for (c in celle) x = c.passa(x)
            b[i] = x.coerceIn(-32768.0, 32767.0).toInt().toShort()
        }
    }
}

/** Il timbro della voce, come lo riassume il modello: più la distanza è piccola, più le voci si somigliano. */
object Timbro {
    fun norma(v: FloatArray): FloatArray {
        val n = sqrt(v.sumOf { it.toDouble() * it }).toFloat()
        return if (n == 0f) v else FloatArray(v.size) { v[it] / n }
    }

    fun media(v: List<FloatArray>): FloatArray {
        val u = v.map { norma(it) }
        return norma(FloatArray(u[0].size) { i -> u.sumOf { it[i].toDouble() }.toFloat() })
    }

    fun distanza(a: FloatArray, b: FloatArray): Double {
        val x = norma(a); val y = norma(b)
        return 1 - x.indices.sumOf { x[it].toDouble() * y[it] }
    }
}

/** Decide se una frase è della persona che ha fatto la taratura. */
class Custode(var profilo: FloatArray?) {
    /** Le soglie vengono da prove su 35 persone: più la frase è corta, più il timbro è incerto e più si è tolleranti. */
    fun riconosce(f: Orecchio.Frase): Boolean {
        val p = profilo ?: return true
        val t = f.timbro ?: return true
        if (t.size != p.size || f.quadri < 40) return true
        return Timbro.distanza(p, t) < if (f.quadri < 120) 0.78 else if (f.quadri <= 250) 0.72 else 0.66
    }
}

/** Trasforma il suono in frasi. Non dipende da Android, così si può provare anche al computer. */
class Orecchio(modello: Model, timbro: SpeakerModel?, private val hz: Int) : AutoCloseable {
    /** quadri = centesimi di secondo di voce su cui è calcolato il timbro. */
    class Frase(val testo: String, val timbro: FloatArray?, val quadri: Int)

    private val comandi = Recognizer(modello, hz.toFloat(), JSONArray(Comandi.grammatica + "[unk]").toString())
    private val libero = Recognizer(modello, hz.toFloat())
    /** Mentre si detta una nota cerca solo "fine nota", che nel testo libero può essere capito male. */
    private val chiusura = Recognizer(modello, hz.toFloat(), JSONArray(listOf("fine nota", "[unk]")).toString())
    private val filtro = FiltroVoce(hz)
    private var eraLibero = false
    private var sospesa: Frase? = null
    private var silenzio = 0

    init { if (timbro != null) { comandi.setSpeakerModel(timbro); libero.setSpeakerModel(timbro) } }

    /** Dimentica l'audio a metà, per esempio dopo che l'app ha parlato. Restituisce la frase rimasta in sospeso. */
    fun azzera(): List<Frase> {
        comandi.reset(); libero.reset(); chiusura.reset(); silenzio = 0
        return listOfNotNull(sospesa).also { sospesa = null }
    }

    fun senti(b: ShortArray, n: Int, testoLibero: Boolean): List<Frase> {
        val out = mutableListOf<Frase>()
        if (testoLibero != eraLibero) { out.addAll(azzera()); eraLibero = testoLibero }
        if (n <= 0) return out
        filtro.applica(b, n)
        if (testoLibero && chiusura.acceptWaveForm(b, n) && JSONObject(chiusura.result).optString("text").trim().endsWith("fine nota")) {
            // Il testo detto subito prima della chiusura si salva, tolta la coda capita male.
            libero.acceptWaveForm(b, n)
            val prima = leggi(libero.finalResult)
            azzera()
            val pulito = prima?.testo.orEmpty().replace(Regex("(?i)(\\s*\\S+)?\\s+not\\S*$|^(\\S+\\s+)?not\\S*$"), "").trim()
            return out + Frase("$pulito fine nota".trim(), prima?.timbro, prima?.quadri ?: 0)
        }
        val r = if (testoLibero) libero else comandi
        if (r.acceptWaveForm(b, n)) {
            var f = leggi(r.result) ?: return out + scaduta(n, false)
            if (testoLibero) return out + f
            sospesa?.let { s ->
                sospesa = null
                // "tre" ... "e venti": stessa misura detta con una pausa in mezzo.
                if (Numeri.prosegue(Numeri.tokens(s.testo), Numeri.tokens(f.testo))) f = Frase(s.testo + " " + f.testo, s.timbro ?: f.timbro, s.quadri)
                else out.add(s)
            }
            if (Numeri.sospesa(Numeri.tokens(f.testo))) { sospesa = f; silenzio = 0 } else out.add(f)
        } else if (sospesa != null) {
            val parla = JSONObject(r.partialResult).optString("partial").replace("[unk]", "").isNotBlank()
            out.addAll(scaduta(n, parla))
        }
        return out
    }

    /** Dopo un numero intero aspetta ancora un attimo i centimetri; se sta già arrivando altra voce, aspetta che finisca. */
    private fun scaduta(n: Int, parla: Boolean): List<Frase> {
        val s = sospesa ?: return emptyList()
        silenzio += n
        if (silenzio < hz * (if (parla) 4 else ATTESA)) return emptyList()
        sospesa = null
        return listOf(s)
    }

    private operator fun Int.times(x: Number): Double = this * x.toDouble()

    private fun leggi(json: String): Frase? {
        val o = JSONObject(json)
        val testo = o.optString("text").trim()
        if (testo.isEmpty()) return null
        val v = o.optJSONArray("spk")
        return Frase(testo, v?.let { a -> FloatArray(a.length()) { a.getDouble(it).toFloat() } }, o.optInt("spk_frames"))
    }

    override fun close() { comandi.close(); libero.close(); chiusura.close() }

    companion object { const val ATTESA = 1.0 }
}
