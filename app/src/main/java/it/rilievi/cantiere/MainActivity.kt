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
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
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
    private lateinit var piano: TextView
    private lateinit var stanza: TextView
    private lateinit var stato: TextView
    private lateinit var messaggio: TextView
    private lateinit var sentito: TextView
    private lateinit var microfono: Button
    private lateinit var elenco: LinearLayout
    private lateinit var scorri: ScrollView
    private val miniature = HashMap<String, Bitmap?>()

    private val scuro = Color.parseColor("#1D2022")
    private val grigio = Color.parseColor("#4A5053")
    private val linea = Color.parseColor("#C3C7C8")
    private val rosso = Color.parseColor("#8F2A12")

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Stato.carica(this)
        piano = testo("", 15f, false, grigio)
        stanza = testo("", 28f, true, scuro).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val testata = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(colonna(piano, stanza), LinearLayout.LayoutParams(0, -2, 1f))
            addView(tasto("Altro", null, CHIARO, 46) { altro() }.apply { setPadding(dp(18), 0, dp(18), dp(4)) }, LinearLayout.LayoutParams(-2, -2))
        }

        elenco = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4)) }
        scorri = ScrollView(this).apply { background = piastra("#E8EAEA", "#E8EAEA", "#A9AEB0", 12); addView(elenco); clipToOutline = true }

        stato = testo("", 14f, true, Color.WHITE)
        messaggio = testo("", 24f, true, Color.WHITE).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
        sentito = testo("", 14f, false, Color.parseColor("#C9CECF")).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val pannello = colonna(stato, messaggio, sentito).apply {
            background = piastra("#2B2F31", "#2B2F31", "#2B2F31", 12); setPadding(dp(18), dp(12), dp(18), dp(12))
        }

        val scritto = EditText(this).apply {
            hint = "Scrivi: parete 4,20 per 2,70"
            background = piastra("#F7F8F8", "#F7F8F8", "#858B8D", 10)
            setPadding(dp(14), 0, dp(14), 0); textSize = 16f; setTextColor(scuro); setHintTextColor(Color.parseColor("#5A6164"))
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

        val sinistra = colonna(
            tasto("Foto", icona(R.drawable.ic_foto), CHIARO, 72) {
                if (Stato.comandi.rilievo.stanze.isEmpty()) { Stato.messaggio = "Prima dimmi la stanza"; disegna() } else scatta()
            },
            tasto("Annulla", icona(R.drawable.ic_annulla), CHIARO, 72) {
                if (Stato.comandi.inNota) { Stato.comandi.scartaNota(); Stato.messaggio = "Nota annullata"; disegna() }
                else Stato.esegui(this@MainActivity, "annulla", false)
            })
        val destra = colonna(
            tasto("Excel", iconaApp("com.microsoft.office.excel", R.drawable.ic_excel), CHIARO, 72) {
                Stato.messaggio = Stato.esporta(this@MainActivity); disegna()
            },
            tasto("WhatsApp", iconaApp("com.whatsapp", R.drawable.ic_chat), VERDE, 72) { invia() })
        listOf(sinistra, destra).forEach { (it.getChildAt(1).layoutParams as LinearLayout.LayoutParams).topMargin = dp(14) }
        microfono = tasto("Avvia", icona(R.drawable.ic_microfono, 38), GIALLO, 124) {
            if (Stato.ascolto) { ferma(); Stato.messaggio = "Ascolto fermato. Le misure sono salvate"; disegna() } else chiediEAvvia()
        }.apply { setPadding(0, dp(24), 0, dp(26)); textSize = 17f }
        val comandi = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(sinistra, LinearLayout.LayoutParams(0, -2, 1f))
            addView(microfono, LinearLayout.LayoutParams(dp(124), dp(124)).apply { leftMargin = dp(14); rightMargin = dp(14) })
            addView(destra, LinearLayout.LayoutParams(0, -2, 1f))
        }

        fun sotto(n: Int, alto: Int = -2, peso: Float = 0f) = LinearLayout.LayoutParams(-1, alto, peso).apply { topMargin = dp(n) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(18))
            addView(testata, sotto(0))
            addView(scorri, sotto(10, 0, 1f))
            addView(pannello, sotto(14))
            addView(scritto, sotto(14, dp(48)))
            addView(comandi, sotto(16))
        })
    }

    override fun onResume() {
        super.onResume()
        Stato.aggiorna = { disegna() }; Stato.apriFotocamera = { scatta() }; Stato.apriWhatsapp = { invia() }
        disegna()
    }

    override fun onPause() { Stato.aggiorna = null; Stato.apriFotocamera = null; Stato.apriWhatsapp = null; super.onPause() }

    private fun testo(s: String, dim: Float, grassetto: Boolean, colore: Int) = TextView(this).apply {
        text = s; textSize = dim; setTextColor(colore)
        if (grassetto) setTypeface(typeface, Typeface.BOLD)
    }

    private fun colonna(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        v.forEach { addView(it, LinearLayout.LayoutParams(-1, -2)) }
    }

    /** Colori di un pulsante in rilievo: sopra, sotto, bordo inferiore, scritta. */
    private class Tinta(val alto: String, val basso: String, val spessore: String, val scritta: String)

    private fun piastra(alto: String, basso: String, bordo: String, raggio: Int) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor(alto), Color.parseColor(basso))).apply {
            cornerRadius = dp(raggio).toFloat(); setStroke(maxOf(1, dp(1)), Color.parseColor(bordo))
        }

    /** Pulsante con spessore visibile, che si abbassa quando lo premi. */
    private fun tasto(s: String, disegno: Drawable?, t: Tinta, alto: Int, azione: () -> Unit) = Button(this).apply {
        val raggio = if (alto > 100) alto / 2 else 12
        val bordo = dp(if (alto > 100) 7 else 5)
        fun faccia(sopra: Int, sotto: Int) = LayerDrawable(arrayOf<Drawable>(
            piastra(t.spessore, t.spessore, t.spessore, raggio), piastra(t.alto, t.basso, t.spessore, raggio))).apply {
            setLayerInset(0, 0, sopra, 0, 0); setLayerInset(1, 0, sopra, 0, sotto)
        }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), faccia(bordo - dp(1), dp(1)))
            addState(intArrayOf(), faccia(0, bordo))
        }
        stateListAnimator = null
        text = s; isAllCaps = false; textSize = 15f; setTextColor(Color.parseColor(t.scritta)); setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(alto); minimumHeight = dp(alto); minWidth = 0; minimumWidth = 0; maxLines = 1
        setPadding(0, dp(if (disegno == null) 0 else 9), 0, dp(if (disegno == null) 5 else 11))
        if (disegno != null) { setCompoundDrawables(null, disegno, null, null); compoundDrawablePadding = dp(2) }
        setOnClickListener { azione() }
    }

    private fun icona(id: Int, lato: Int = 28): Drawable? = getDrawable(id)?.apply { setBounds(0, 0, dp(lato), dp(lato)) }

    /** L'icona vera dell'app installata sul telefono; se manca, una generica. */
    private fun iconaApp(pacchetto: String, riserva: Int): Drawable? =
        try { packageManager.getApplicationIcon(pacchetto).apply { setBounds(0, 0, dp(28), dp(28)) } }
        catch (e: PackageManager.NameNotFoundException) { icona(riserva) }

    private fun altro() {
        AlertDialog.Builder(this).setItems(arrayOf("Nuovo rilievo", "Condividi l'Excel", "Il mio numero WhatsApp")) { _, i ->
            when (i) {
                0 -> nuovo()
                1 -> if (Stato.ultimoFile != null) condividi() else { Stato.messaggio = "Prima crea l'Excel"; disegna() }
                else -> chiediNumero(false)
            }
        }.show()
    }

    private fun riga(nome: String, valore: String, figlia: Boolean, azione: () -> Unit) = LinearLayout(this).apply {
        val colore = if (figlia) rosso else scuro
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(44)
        setPadding(dp(if (figlia) 18 else 0), dp(8), 0, dp(8))
        addView(testo(nome, 17f, false, colore), LinearLayout.LayoutParams(0, -2, 1f))
        if (valore.isNotEmpty()) addView(testo(valore, 17f, true, colore), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10) })
        setOnClickListener { azione() }
    }

    private fun disegna() {
        val c = Stato.comandi
        val ora = c.rilievo.stanze.lastOrNull()
        piano.text = ora?.piano?.ifEmpty { "Rilievo in corso" } ?: c.rilievo.piano.ifEmpty { "Nuovo rilievo" }
        stanza.text = ora?.nome ?: "Rilievi cantiere"
        val (scritta, tinta) = when {
            c.inNota -> "Scrivo la nota" to "#FFD34D"
            c.inAttesa -> "Aspetto che completi il comando" to "#FFD34D"
            Stato.ascolto -> "In ascolto" to "#7FE0A3"
            else -> "Microfono spento" to "#C9CECF"
        }
        stato.text = scritta; stato.setTextColor(Color.parseColor(tinta))
        messaggio.text = Stato.messaggio
        sentito.text = if (Stato.sentito.isEmpty()) "" else "Ho sentito: ${Stato.sentito}"
        sentito.visibility = if (Stato.sentito.isEmpty()) View.GONE else View.VISIBLE
        microfono.text = if (Stato.ascolto) "Ferma" else "Avvia"
        elenco.removeAllViews()
        fun divisore() = elenco.addView(View(this).apply { setBackgroundColor(linea) }, LinearLayout.LayoutParams(-1, maxOf(1, dp(1))))
        if (c.rilievo.stanze.isEmpty()) elenco.addView(testo("Qui vedrai le misure. Premi Avvia e di' il piano, poi la stanza.", 17f, false, grigio).apply { setPadding(0, dp(12), 0, dp(12)) })
        for (s in c.rilievo.stanze) {
            elenco.addView(testo(listOf(s.piano, s.nome).filter { it.isNotEmpty() }.joinToString(", "), 18f, true, scuro).apply { setPadding(0, dp(12), 0, dp(6)) })
            var pareti = 0; var soffitti = 0
            s.voci.forEachIndexed { i, v ->
                divisore()
                if (v.tipo == Tipo.FOTO) {
                    val mini = miniature.getOrPut(v.nome) {
                        BitmapFactory.decodeFile(File(Stato.cartellaFoto(this), v.nome).path, BitmapFactory.Options().apply { inSampleSize = 8 })
                    }
                    elenco.addView(ImageView(this).apply {
                        setImageBitmap(mini); contentDescription = "Foto"; scaleType = ImageView.ScaleType.FIT_START
                        setPadding(0, dp(8), 0, dp(8)); setOnClickListener { mostraFoto(s, i, v) }
                    }, LinearLayout.LayoutParams(-1, dp(120)))
                    return@forEachIndexed
                }
                val figlia = v.tipo == Tipo.DETRAZIONE || v.tipo == Tipo.DETRAZIONE_SOFFITTO
                val nome = when {
                    v.tipo.parete -> v.etichetta().replaceFirst("Parete", "Parete ${++pareti}")
                    v.tipo.soffitto -> v.etichetta().replaceFirst("Soffitto", "Soffitto ${++soffitti}")
                    v.tipo == Tipo.DETRAZIONE && v.nome.isNotEmpty() -> Rilievo.maiuscola(v.nome)
                    v.tipo == Tipo.NOTA -> v.parlato()
                    else -> v.etichetta()
                }
                val valore = when (v.tipo) {
                    Tipo.NOTA -> ""
                    Tipo.SPALLA -> v.parlato().removePrefix("Spalla ")
                    else -> v.valori.joinToString(" × ") { Rilievo.virgola(it) }
                }
                elenco.addView(riga(nome, valore, figlia) { correggi(s, i, v) })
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

    private companion object {
        const val FOTO = 7
        val CHIARO = Tinta("#FAFBFB", "#D9DDDD", "#6E7477", "#1D2022")
        val VERDE = Tinta("#2C8A52", "#1A6B3B", "#0B3F20", "#FFFFFF")
        val GIALLO = Tinta("#FFD34D", "#F0AB00", "#946D00", "#1D2022")
    }

    private fun avviaAscolto() {
        Stato.ascolto = true
        startForegroundService(Intent(this, AscoltoService::class.java))
        disegna()
    }
}
