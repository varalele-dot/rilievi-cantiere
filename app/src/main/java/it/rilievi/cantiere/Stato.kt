package it.rilievi.cantiere

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Il rilievo in corso, condiviso tra schermata e servizio. Si usa solo dal thread principale. */
object Stato {
    val comandi = Comandi()
    var ascolto = false
    var messaggio = "Premi Avvia rilievo"
    var sentito = ""
    var ultimoFile: Uri? = null
    var aggiorna: (() -> Unit)? = null
    private var caricato = false

    private fun file(c: Context) = File(c.filesDir, "rilievo.txt")

    fun carica(c: Context) {
        if (caricato) return
        caricato = true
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
        if (esiti.isNotEmpty() || comandi.inNota || comandi.inAttesa) sentito = frase
        if (esiti.isNotEmpty()) {
            salva(c)
            messaggio = esiti.joinToString(". ") { it.risposta }
            if (esiti.any { it.fine }) messaggio = esporta(c)
        }
        aggiorna?.invoke()
        return esiti
    }

    fun esporta(c: Context): String {
        if (comandi.rilievo.stanze.isEmpty()) return "Il rilievo è vuoto"
        val nome = "Rilievo " + SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.ITALY).format(Date()) + ".xlsx"
        return try {
            val uri = c.contentResolver.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, nome)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/Rilievi")
            })!!
            c.contentResolver.openOutputStream(uri)!!.use { Excel.scrivi(comandi.rilievo, it) }
            ultimoFile = uri
            "Excel salvato in Documenti, cartella Rilievi"
        } catch (e: Exception) { "Excel non salvato: ${e.message}" }
    }

    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
}
