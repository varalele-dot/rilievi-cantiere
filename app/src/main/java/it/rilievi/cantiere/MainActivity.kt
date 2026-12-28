package it.rilievi.cantiere

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var messaggio: TextView
    private lateinit var sentito: TextView
    private lateinit var avvia: Button
    private lateinit var condividi: Button
    private val miniature = HashMap<String, Bitmap?>()
    private lateinit var elenco: LinearLayout
    private lateinit var scorri: ScrollView

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Stato.carica(this)
        messaggio = testo("", 22f, true)
        sentito = testo("", 14f, false).apply { setTextColor(Color.DKGRAY) }
        avvia = bottone("Avvia rilievo") { if (Stato.ascolto) { ferma(); Stato.messaggio = "Ascolto fermato. Le misure sono salvate"; disegna() } else chiediEAvvia() }.apply { textSize = 20f; minHeight = dp(72) }
        condividi = bottone("Condividi") { condividi() }
        elenco = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scorri = ScrollView(this).apply { addView(elenco) }
        val scritto = EditText(this).apply {
            hint = "Oppure scrivi: parete 4,20 per 2,70"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { v, _, _ ->
                val esiti = Stato.esegui(this@MainActivity, v.text.toString(), false)
                if (esiti.isEmpty()) { Stato.messaggio = "Comando non riconosciuto"; disegna() }
                else if (esiti.all { it.ok }) v.text = ""
                if (esiti.any { it.fine }) ferma()
                true
            }
        }
        val pagina = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(messaggio); addView(sentito); addView(avvia)
            addView(fila(bottone("Annulla") {
                if (Stato.comandi.inNota) { Stato.comandi.scartaNota(); Stato.messaggio = "Nota annullata"; disegna() }
                else Stato.esegui(this@MainActivity, "annulla", false)
            },
                bottone("Foto") {
                    if (Stato.comandi.rilievo.stanze.isEmpty()) { Stato.messaggio = "Prima dimmi la stanza"; disegna() } else scatta()
                }))
            addView(fila(bottone("Crea Excel") { Stato.messaggio = Stato.esporta(this@MainActivity); disegna() },
                bottone("Invia su WhatsApp") { invia() }))
            addView(fila(bottone("Nuovo rilievo") { nuovo() }, condividi, bottone("Mio numero") { chiediNumero(false) }))
            addView(scritto)
            addView(scorri, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(pagina)
    }

    override fun onResume() { super.onResume(); Stato.aggiorna = { disegna() }
        Stato.apriFotocamera = { scatta() }; Stato.apriWhatsapp = { invia() }; disegna() }
    override fun onPause() { Stato.aggiorna = null; Stato.apriFotocamera = null; Stato.apriWhatsapp = null; super.onPause() }

    private fun testo(s: String, dim: Float, grassetto: Boolean) = TextView(this).apply {
        text = s; textSize = dim; setTextColor(Color.BLACK); setPadding(0, dp(6), 0, dp(6))
        if (grassetto) setTypeface(typeface, Typeface.BOLD)
    }

    private fun bottone(s: String, azione: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 16f; minHeight = dp(52); setOnClickListener { azione() }
    }

    private fun fila(vararg v: Button) = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        v.forEach { if (v.size > 2) it.textSize = 14f; addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
    }

    private fun disegna() {
        messaggio.text = Stato.messaggio
        sentito.text = if (Stato.sentito.isEmpty()) "" else "Ho sentito: ${Stato.sentito}"
        avvia.text = if (Stato.ascolto) "Ferma ascolto" else "Avvia rilievo"
        condividi.isEnabled = Stato.ultimoFile != null
        elenco.removeAllViews()
        for (s in Stato.comandi.rilievo.stanze) {
            elenco.addView(testo(listOf(s.piano, s.nome).filter { it.isNotEmpty() }.joinToString(", "), 19f, true))
            s.voci.forEachIndexed { i, v ->
                if (v.tipo == Tipo.FOTO) {
                    val mini = miniature.getOrPut(v.nome) {
                        BitmapFactory.decodeFile(File(Stato.cartellaFoto(this), v.nome).path, BitmapFactory.Options().apply { inSampleSize = 8 })
                    }
                    elenco.addView(ImageView(this).apply {
                        setImageBitmap(mini); contentDescription = "Foto"; scaleType = ImageView.ScaleType.FIT_START
                        setPadding(0, dp(6), 0, dp(6)); setOnClickListener { mostraFoto(s, i, v) }
                    }, LinearLayout.LayoutParams(-1, dp(120), 0f))
                    return@forEachIndexed
                }
                elenco.addView(testo((if (v.tipo == Tipo.DETRAZIONE) "     " else "") + v.parlato(), 17f, false).apply {
                    minHeight = dp(44); setOnClickListener { correggi(s, i, v) }
                })
            }
        }
        scorri.post { scorri.fullScroll(View.FOCUS_DOWN) }
    }

    /** Tocca una misura per correggerla o eliminarla. */
    private fun correggi(s: Stanza, i: Int, v: Voce) {
        val campo = EditText(this).apply {
            setText(if (v.tipo == Tipo.NOTA) v.nome else v.valori.joinToString(" per ") { Rilievo.virgola(it) })
        }
        fun ancoraLi() = s in Stato.comandi.rilievo.stanze && s.voci.getOrNull(i) === v
        fun fatto(msg: String) { Stato.messaggio = msg; Stato.salva(this); disegna() }
        AlertDialog.Builder(this).setTitle(v.etichetta()).setView(campo)
            .setPositiveButton("Salva") { _, _ ->
                val scritto = campo.text.toString().trim()
                val nuova = if (v.tipo == Tipo.NOTA) v.copy(nome = scritto)
                    else v.copy(valori = Numeri.misure(Numeri.tokens(scritto), "per") ?: emptyList())
                val errore = nuova.errore()
                if (!ancoraLi()) fatto("Il rilievo è cambiato, riprova")
                else if (errore != null) fatto("Non corretta. $errore")
                else { Stato.comandi.modifica { s.voci[i] = nuova }; fatto("Corretta: ${nuova.parlato()}") }
            }
            .setNeutralButton("Elimina") { _, _ ->
                if (ancoraLi()) { Stato.comandi.modifica { Stato.comandi.rilievo.elimina(s, i) }; fatto("Eliminata") }
            }
            .setNegativeButton("Chiudi", null).show()
    }

    private fun nuovo() {
        AlertDialog.Builder(this).setTitle("Nuovo rilievo")
            .setMessage("Il rilievo attuale viene cancellato dall'app. I file Excel già creati restano.")
            .setPositiveButton("Cancella e ricomincia") { _, _ ->
                ferma(); miniature.clear(); Stato.nuovo(this); disegna()
            }.setNegativeButton("Chiudi", null).show()
    }

    private fun mostraFoto(s: Stanza, i: Int, v: Voce) {
        val o = BitmapFactory.Options().apply { inSampleSize = 2 }
        val vista = ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeFile(File(Stato.cartellaFoto(this@MainActivity), v.nome).path, o)); adjustViewBounds = true
        }
        AlertDialog.Builder(this).setTitle("Foto, ${s.nome}").setView(vista)
            .setNeutralButton("Elimina") { _, _ ->
                if (s in Stato.comandi.rilievo.stanze && s.voci.getOrNull(i) === v) {
                    Stato.comandi.modifica { Stato.comandi.rilievo.elimina(s, i) }
                    Stato.messaggio = "Foto eliminata"; Stato.salva(this); disegna()
                }
            }.setNegativeButton("Chiudi", null).show()
    }

    /** Apre la fotocamera del telefono. Stanza e destinazione restano scritte: Android può chiudere l'app nel frattempo. */
    private fun scatta() {
        val indice = Stato.comandi.rilievo.stanze.size - 1
        if (indice < 0) return
        try {
            val uri = contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "rilievo-${System.currentTimeMillis()}.jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Rilievi")
            })!!
            Stato.pref(this).edit().putString("fotoUri", uri.toString()).putInt("fotoStanza", indice).apply()
            val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            i.clipData = ClipData.newRawUri("foto", uri)
            startActivityForResult(i, FOTO)
        } catch (e: Exception) { Stato.messaggio = "Fotocamera non disponibile: ${e.message}"; disegna() }
    }

    override fun onActivityResult(codice: Int, esito: Int, dati: Intent?) {
        super.onActivityResult(codice, esito, dati)
        if (codice != FOTO) return
        val uri = Stato.pref(this).getString("fotoUri", null)?.let { Uri.parse(it) } ?: return
        val indice = Stato.pref(this).getInt("fotoStanza", -1)
        Stato.pref(this).edit().remove("fotoUri").apply()
        val app = applicationContext
        if (esito != RESULT_OK) { app.contentResolver.delete(uri, null, null); Stato.messaggio = "Foto annullata"; return }
        Stato.messaggio = "Salvo la foto…"
        thread {
            val nome = "foto-${System.currentTimeMillis()}.jpg"
            val errore = try {
                val b = Stato.riduci(app, uri) ?: throw IllegalStateException("immagine vuota")
                File(Stato.cartellaFoto(app), nome).writeBytes(b)
                // Anche nella galleria resta solo la versione ridotta.
                app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(b) }
                null
            } catch (e: Throwable) { e.message ?: "errore" }
            runOnUiThread {
                Stato.messaggio = if (errore != null) "Foto non salvata: $errore"
                    else if (Stato.comandi.aggiungiFoto(indice, nome)) { Stato.salva(app); "Foto aggiunta a ${Stato.comandi.rilievo.stanze[indice].nome}" }
                    else "Foto non salvata: la stanza non c'è più"
                Stato.aggiorna?.invoke()
            }
        }
    }

    /** Il numero resta solo sul telefono. Vuoto = si sceglie la chat ogni volta. */
    private fun chiediNumero(poiInvia: Boolean) {
        val campo = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_PHONE; hint = "Per esempio 333 1234567"
            setText(Stato.pref(this@MainActivity).getString("numero", ""))
        }
        AlertDialog.Builder(this).setTitle("Il tuo numero WhatsApp")
            .setMessage("L'Excel verrà inviato a questo numero. Se lo lasci vuoto scegli la chat ogni volta.").setView(campo)
            .setPositiveButton("Salva") { _, _ ->
                Stato.pref(this).edit().putString("numero", campo.text.toString().trim()).apply()
                if (poiInvia) invia()
            }.setNegativeButton("Chiudi", null).show()
    }

    /** Apre WhatsApp con l'Excel allegato: l'ultimo tocco su Invia spetta sempre alla persona. */
    private fun invia() {
        if (Stato.daEsportare(this)) { Stato.messaggio = Stato.esporta(this); disegna() }
        if (Stato.daEsportare(this)) return
        val numero = Stato.pref(this).getString("numero", null) ?: return chiediNumero(true)
        val i = Intent(Intent.ACTION_SEND).setType(Stato.MIME).setPackage("com.whatsapp")
            .putExtra(Intent.EXTRA_STREAM, Stato.ultimoFile).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("Excel", Stato.ultimoFile)
        Telefono.internazionale(numero)?.let { i.putExtra("jid", "$it@s.whatsapp.net") }
        try { startActivity(i) }
        catch (e: ActivityNotFoundException) { Stato.messaggio = "WhatsApp non trovato: usa Condividi"; disegna() }
    }

    private fun condividi() {
        val i = Intent(Intent.ACTION_SEND).setType(Stato.MIME).putExtra(Intent.EXTRA_STREAM, Stato.ultimoFile)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, "Condividi l'Excel"))
    }

    private fun ferma() { stopService(Intent(this, AscoltoService::class.java)) }

    private fun chiediEAvvia() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) avviaAscolto()
        else requestPermissions(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(codice: Int, permessi: Array<String>, esiti: IntArray) {
        super.onRequestPermissionsResult(codice, permessi, esiti)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) avviaAscolto()
        else { Stato.messaggio = "Serve il permesso del microfono"; disegna() }
    }

    private companion object { const val FOTO = 7 }

    private fun avviaAscolto() {
        Stato.ascolto = true
        startForegroundService(Intent(this, AscoltoService::class.java))
        disegna()
    }
}
