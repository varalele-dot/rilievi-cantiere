package it.rilievi.cantiere

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Il rilievo in corso, condiviso tra schermata e servizio. Si usa solo dal thread principale. */
object Stato {
    val comandi = Comandi()
    var ascolto = false
    var messaggio = "Premi Avvia"
    var sentito = ""
    var ultimoFile: Uri? = null
    var aggiorna: (() -> Unit)? = null
    /** Impostate dalla schermata solo quando è visibile: Android non lascia aprire altre app a schermo spento. */
    var apriFotocamera: (() -> Unit)? = null
    var apriWhatsapp: (() -> Unit)? = null
    var apriSchizzo: (() -> Unit)? = null
    /** Se impostata, riceve lei tutto quello che si sente: serve alla taratura e ai testi degli schizzi. */
    @Volatile var dettatura: ((Orecchio.Frase) -> Unit)? = null
    /** Fa parlare l'app, se l'ascolto è attivo. */
    var parla: ((String) -> Unit)? = null
    /** Il microfono sta già ascoltando davvero. */
    var pronto = false
    /** Il rilievo è finito e l'ascolto si sta spegnendo. */
    var inChiusura = false
    val custode = Custode(null)
    private var caricato = false

    fun pref(c: Context) = c.getSharedPreferences("rilievi", Context.MODE_PRIVATE)
    fun soloMiaVoce(c: Context) = custode.profilo != null && pref(c).getBoolean("soloMiaVoce", true)
    fun salvaTimbro(c: Context, v: FloatArray?) {
        custode.profilo = v
        pref(c).edit().apply { if (v == null) remove("timbro") else putString("timbro", v.joinToString(";")).putBoolean("soloMiaVoce", true) }.apply()
    }

    fun cartellaFoto(c: Context) = File(c.filesDir, "foto").apply { mkdirs() }
    private fun impronta() = comandi.rilievo.salva().hashCode().toString()

    /** Vero se dopo l'ultimo Excel il rilievo è cambiato. */
    fun daEsportare(c: Context) = ultimoFile == null || pref(c).getString("esportato", "") != impronta()

    private fun file(c: Context) = File(c.filesDir, "rilievo.txt")

    fun carica(c: Context) {
        if (caricato) return
        caricato = true
        ultimoFile = pref(c).getString("ultimoFile", null)?.let { Uri.parse(it) }
        custode.profilo = try { pref(c).getString("timbro", null)?.split(';')?.map { it.toFloat() }?.toFloatArray() } catch (e: NumberFormatException) { null }
        val f = file(c)
        if (f.exists()) try { comandi.rilievo = Rilievo.carica(f.readText()) }
        catch (e: Exception) { f.copyTo(File(c.filesDir, "rilievo-danneggiato.txt"), true) }
    }

    /** Scrive prima un file provvisorio, così uno spegnimento a metà non rovina i dati. */
    fun salva(c: Context) {
        val tmp = File(c.filesDir, "rilievo.tmp")
        tmp.writeText(comandi.rilievo.salva())
        tmp.renameTo(file(c))
    }

    fun esegui(c: Context, frase: String, voce: Boolean): List<Comandi.Esito> {
        val esiti = comandi.esegui(frase, voce)
        if (esiti.isNotEmpty() || comandi.libero != null || comandi.inAttesa) sentito = frase.replace("para spigoli", "paraspigoli")
        if (esiti.isNotEmpty()) {
            salva(c)
            messaggio = esiti.joinToString(". ") { it.risposta }
            if (esiti.any { it.foto }) {
                val apri = apriFotocamera
                if (apri != null) apri() else messaggio = "Accendi lo schermo e apri l'app per fare la foto"
            }
            if (esiti.any { it.schizzo }) {
                val apri = apriSchizzo
                if (apri != null) apri() else messaggio = "Accendi lo schermo e apri l'app per disegnare"
            }
            if (esiti.any { it.fine }) {
                val prima = ultimoFile
                messaggio = esporta(c)
                if (ultimoFile != prima) apriWhatsapp?.invoke()
            }
        }
        aggiorna?.invoke()
        return esiti
    }

    fun esporta(c: Context): String {
        if (comandi.rilievo.stanze.isEmpty()) return "Il rilievo è vuoto"
        // Con il titolo: "Casa Rossi 30-12.xlsx". Se esiste già, il telefono aggiunge (1).
        val titolo = comandi.rilievo.titolo.map { if (it in "\\/:*?\"<>|" || it < ' ') ' ' else it }.joinToString("").trim().take(80)
        val nome = (if (titolo.isEmpty()) "Rilievo " + SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ITALY).format(Date())
            else titolo + SimpleDateFormat(" dd-MM", Locale.ITALY).format(Date())) + ".xlsx"
        return try {
            val uri = c.contentResolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, nome)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/Rilievi")
            })!!
            c.contentResolver.openOutputStream(uri)!!.use { Excel.scrivi(comandi.rilievo, it, cartellaFoto(c)) }
            ultimoFile = uri
            pref(c).edit().putString("ultimoFile", uri.toString()).putString("esportato", impronta()).apply()
            "Excel salvato. Ora puoi inviarlo su WhatsApp"
        } catch (e: Exception) { "Excel non salvato: ${e.message}" }
    }

    fun nuovo(c: Context) {
        comandi.nuovoRilievo(); comandi.chiediTitolo()
        cartellaFoto(c).listFiles()?.forEach { it.delete() }
        ultimoFile = null; sentito = ""; messaggio = Comandi.CHIEDI_TITOLO
        pref(c).edit().remove("ultimoFile").remove("esportato").apply()
        salva(c)
    }

    const val MAX_FOTO = 1_000_000

    /** Raddrizza e riduce lo scatto: lato lungo 1600 pixel e mai oltre 1 MB. Da usare fuori dal thread principale. */
    fun riduci(c: Context, uri: Uri): ByteArray? {
        val r = c.contentResolver
        val misura = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, misura) }
        val lato = maxOf(misura.outWidth, misura.outHeight)
        if (lato <= 0) return null
        val gradi = r.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.let {
            when (it) { ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f }
        }
        val o = BitmapFactory.Options()
        o.inSampleSize = 1
        while (lato / (o.inSampleSize * 2) >= 1600) o.inSampleSize *= 2
        val b = r.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) } ?: return null
        var pixel = 1600f
        while (true) {
            val s = minOf(1f, pixel / maxOf(b.width, b.height))
            val m = Matrix().apply { postScale(s, s); postRotate(gradi) }
            val ridotta = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
            for (q in intArrayOf(82, 70, 58)) {
                val out = ByteArrayOutputStream()
                ridotta.compress(Bitmap.CompressFormat.JPEG, q, out)
                if (out.size() <= MAX_FOTO) return out.toByteArray()
            }
            pixel *= 0.75f
        }
    }

    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
}
