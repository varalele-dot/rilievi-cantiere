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
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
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
    private lateinit var logoPiccolo: LinearLayout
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
        // Il logo piccolo accompagna il lavoro; a rilievo vuoto c'è quello grande al posto dell'elenco.
        logoPiccolo = logo(36, 5, LinearLayout.HORIZONTAL)
        val testata = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(colonna(piano, stanza), LinearLayout.LayoutParams(0, -2, 1f))
            addView(logoPiccolo, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10) })
        }

        elenco = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4)) }
        scorri = ScrollView(this).apply { background = piastra("#E8EAEA", "#E8EAEA", "#A9AEB0", 12); addView(elenco); isFillViewport = true; clipToOutline = true }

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
            setOnEditorActionListener { v, _, e ->
                // Le tastiere fisiche avvisano due volte, quando premi e quando lasci.
                if ((e != null && e.action != KeyEvent.ACTION_DOWN) || v.text.isBlank()) return@setOnEditorActionListener true
                val esiti = Stato.esegui(this@MainActivity, v.text.toString(), false)
                if (esiti.isEmpty()) { Stato.messaggio = "Comando non riconosciuto"; disegna() }
                else if (esiti.all { it.ok }) v.text = ""
                if (esiti.any { it.fine }) ferma()
                true
            }
        }

        val sinistra = colonna(
            tasto("Foto", icona(R.drawable.ic_foto), CHIARO, 66) {
                if (Stato.comandi.rilievo.stanze.isEmpty()) { Stato.messaggio = "Prima dimmi la stanza"; disegna() } else scatta()
            },
            tasto("Schizzo", icona(R.drawable.ic_schizzo), CHIARO, 66) {
                if (Stato.comandi.rilievo.stanze.isEmpty()) { Stato.messaggio = "Prima dimmi la stanza"; disegna() } else schizza()
            },
            tasto("Annulla", icona(R.drawable.ic_annulla), CHIARO, 66) {
                if (Stato.comandi.libero != null) { Stato.comandi.scarta(); Stato.messaggio = "Annullato"; disegna() }
                else Stato.esegui(this@MainActivity, "annulla", false)
            })
        val destra = colonna(
            tasto("Excel", iconaApp("com.microsoft.office.excel", R.drawable.ic_excel), CHIARO, 66) {
                Stato.messaggio = Stato.esporta(this@MainActivity); disegna()
            },
            tasto("WhatsApp", iconaApp("com.whatsapp", R.drawable.ic_chat), VERDE, 66) { invia() },
            tasto("Altro", icona(R.drawable.ic_altro), CHIARO, 66) { altro() })
        listOf(sinistra, destra).forEach { c -> for (i in 1..2) (c.getChildAt(i).layoutParams as LinearLayout.LayoutParams).topMargin = dp(10) }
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
        Stato.aggiorna = { disegna() }; Stato.apriFotocamera = { scatta() }; Stato.apriWhatsapp = { invia() }; Stato.apriSchizzo = { schizza() }
        disegna()
    }

    override fun onPause() { Stato.aggiorna = null; Stato.apriFotocamera = null; Stato.apriWhatsapp = null; Stato.apriSchizzo = null; super.onPause() }

    private fun testo(s: String, dim: Float, grassetto: Boolean, colore: Int) = TextView(this).apply {
        text = s; textSize = dim; setTextColor(colore)
        if (grassetto) setTypeface(typeface, Typeface.BOLD)
    }

    /** Le tre figure del logo della ditta. */
    private fun logo(lato: Int, spazio: Int, verso: Int) = LinearLayout(this).apply {
        orientation = verso; contentDescription = "Logo della ditta"
        listOf(R.drawable.logo_blu, R.drawable.logo_grigio, R.drawable.logo_arancio).forEachIndexed { i, id ->
            addView(ImageView(this@MainActivity).apply { setImageResource(id) }, LinearLayout.LayoutParams(dp(lato), dp(lato)).apply {
                if (i > 0) { if (verso == LinearLayout.VERTICAL) topMargin = dp(spazio) else leftMargin = dp(spazio) }
            })
        }
    }

    private fun colonna(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        v.forEach { addView(it, LinearLayout.LayoutParams(-1, -2)) }
    }

    private val stile by lazy { Stile(this) }
    private fun piastra(alto: String, basso: String, bordo: String, raggio: Int) = stile.piastra(alto, basso, bordo, raggio)
    private fun tasto(s: String, disegno: Drawable?, t: Stile.Tinta, alto: Int, azione: () -> Unit) = stile.tasto(s, disegno, t, alto, azione)
    private fun icona(id: Int, lato: Int = 26) = stile.icona(id, lato)

    /** L'icona vera dell'app installata sul telefono; se manca, una generica. */
    private fun iconaApp(pacchetto: String, riserva: Int): Drawable? =
        try { packageManager.getApplicationIcon(pacchetto).apply { setBounds(0, 0, dp(26), dp(26)) } }
        catch (e: PackageManager.NameNotFoundException) { icona(riserva) }

    private fun altro() {
        val timbro = Stato.custode.profilo != null
        val voci = mutableListOf<Pair<String, () -> Unit>>(
            "Nuovo rilievo" to { nuovo() },
            "Condividi l'Excel" to { if (Stato.ultimoFile != null) condividi() else { Stato.messaggio = "Prima crea l'Excel"; disegna() } },
            "Il mio numero WhatsApp" to { chiediNumero(false) },
            (if (timbro) "Rifai la taratura della voce" else "Impara la mia voce") to { conMicrofono { tara() } })
        if (timbro) voci.add((if (Stato.soloMiaVoce(this)) "Ascolta tutte le voci" else "Ascolta solo la mia voce") to {
            val solo = !Stato.soloMiaVoce(this)
            Stato.pref(this).edit().putBoolean("soloMiaVoce", solo).apply()
            Stato.messaggio = if (solo) "Ascolto solo la tua voce" else "Ascolto tutte le voci"; disegna()
        })
        AlertDialog.Builder(this).setItems(voci.map { it.first }.toTypedArray()) { _, i -> voci[i].second() }.show()
    }

    /** Al primo avvio propone di imparare la voce di chi usa l'app. */
    private fun proponiTaratura(poi: () -> Unit) {
        if (Stato.custode.profilo != null || Stato.pref(this).getBoolean("taraturaProposta", false)) { poi(); return }
        Stato.pref(this).edit().putBoolean("taraturaProposta", true).apply()
        AlertDialog.Builder(this).setTitle("Imparo la tua voce")
            .setMessage("Leggi ad alta voce ${FRASI.size} frasi, ci vuole meno di un minuto. Dopo, l'app ignorerà gran parte delle altre voci. Fallo in un posto tranquillo.")
            .setCancelable(false)
            .setPositiveButton("Inizia") { _, _ -> tara() }
            .setNegativeButton("Più tardi") { _, _ -> poi() }.show()
    }

    private fun tara() {
        val frase = testo("", 21f, true, scuro); val stato = testo("", 15f, false, grigio).apply { setPadding(0, dp(12), 0, 0) }
        val raccolti = mutableListOf<FloatArray>(); var n = 0; var parole = 0; var aperto = true
        val corpo = colonna(frase, stato).apply { setPadding(dp(22), dp(14), dp(22), dp(4)) }
        val d = AlertDialog.Builder(this).setTitle("Leggi ad alta voce").setView(corpo).setCancelable(false)
            .setNegativeButton("Interrompi", null).create()
        fun mostra() { frase.text = FRASI[n]; d.setTitle("Frase ${n + 1} di ${FRASI.size}") }
        fun aggiornaStato() {
            if (!aperto) return
            stato.text = if (!Stato.ascolto) "Il microfono si è fermato: interrompi e riprova" else if (Stato.pronto) "Ti ascolto…" else "Preparo il microfono, aspetta un attimo…"
            stato.postDelayed({ aggiornaStato() }, 400)
        }
        mostra()
        d.setOnDismissListener {
            aperto = false; Stato.dettatura = null
            if (n < FRASI.size) {
                Stato.messaggio = "Taratura interrotta. La trovi in Altro"
                if (Stato.pronto) riprendiDomande()
                disegna()
            }
        }
        Stato.dettatura = { f ->
            if (f.timbro != null && f.quadri >= 100) raccolti.add(f.timbro)
            parole += f.testo.split(' ').size
            // Si va avanti quando è stata letta più di metà della frase.
            if (parole >= FRASI[n].split(' ').size * 0.6) {
                parole = 0; n++
                if (n < FRASI.size) mostra()
                else {
                    val buona = raccolti.size >= 4
                    if (buona) Stato.salvaTimbro(this, Timbro.media(raccolti))
                    d.dismiss()
                    Stato.messaggio = if (buona) "Ho imparato la tua voce" else "Ho sentito troppo poco. Rifai la taratura da Altro"
                    if (!riprendiDomande()) Stato.parla?.invoke(Stato.messaggio)
                    disegna()
                }
            }
        }
        if (!Stato.ascolto) avviaAscolto()
        d.show(); aggiornaStato()
    }

    /** Dopo la taratura si torna alle domande iniziali, se il rilievo è vuoto. */
    private fun riprendiDomande(): Boolean {
        val d = Stato.comandi.domanda() ?: return false
        Stato.messaggio = "${Stato.messaggio}. $d"
        Stato.parla?.invoke(Stato.messaggio)
        return true
    }

    /** Accende l'ascolto; se il rilievo precedente si sta ancora chiudendo aspetta che finisca. */
    private fun accendi() {
        if (Stato.inChiusura) { ferma(); window.decorView.postDelayed({ accendi() }, 300); return }
        if (!Stato.ascolto) conMicrofono { proponiTaratura { avviaAscolto() } }
    }

    private fun schizza() {
        val i = Stato.comandi.rilievo.stanze.size - 1
        if (i >= 0) startActivity(Intent(this, SchizzoActivity::class.java).putExtra("stanza", i))
    }

    private fun riga(nome: String, valore: String, figlia: Boolean, azione: () -> Unit) = LinearLayout(this).apply {
        val colore = if (figlia) rosso else scuro
        gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(44)
        setPadding(dp(if (figlia) 18 else 0), dp(8), 0, dp(8))
        addView(testo(nome, 17f, false, colore), LinearLayout.LayoutParams(0, -2, 1f))
        if (valore.isNotEmpty()) addView(testo(valore, 17f, true, colore).apply { gravity = Gravity.END }, (if (valore.length > 24) LinearLayout.LayoutParams(0, -2, 1.4f) else LinearLayout.LayoutParams(-2, -2)).apply { leftMargin = dp(10) })
        setOnClickListener { azione() }
    }

    private fun disegna() {
        val c = Stato.comandi
        val ora = c.rilievo.stanze.lastOrNull()
        piano.text = listOf(if (ora != null) c.rilievo.titolo else "", ora?.piano ?: c.rilievo.piano).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { if (ora == null) "Nuovo rilievo" else "Rilievo in corso" }
        stanza.text = ora?.nome ?: c.rilievo.titolo.ifEmpty { "Rilievi cantiere" }
        // Accanto al logo i nomi lunghi si scrivono più piccoli, per vederli interi.
        stanza.textSize = if (ora != null && stanza.text.length > 12) 21f else 28f
        val (scritta, tinta) = when {
            c.libero == Comandi.Libero.TITOLO -> "Di' il nome del rilievo" to "#FFD34D"
            c.libero == Comandi.Libero.NOME_NOTA -> "Di' il titolo della nota" to "#FFD34D"
            c.libero != null -> "Scrivo la nota: chiudi con fine nota" to "#FFD34D"
            c.inElenco -> "Detta le misure: chiudi con stop" to "#FFD34D"
            c.nomeAtteso == "piano" -> "Di' il piano" to "#FFD34D"
            c.nomeAtteso != null -> "Di' la stanza" to "#FFD34D"
            c.inAttesa -> "Aspetto le misure" to "#FFD34D"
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
        val vuoto = c.rilievo.stanze.isEmpty()
        logoPiccolo.visibility = if (vuoto) View.GONE else View.VISIBLE
        elenco.gravity = if (vuoto) Gravity.CENTER else Gravity.TOP
        if (vuoto) {
            elenco.addView(logo(84, 12, LinearLayout.VERTICAL), LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })
            elenco.addView(testo(if (Stato.ascolto) "Qui compariranno le misure" else "Premi Avvia per iniziare", 16f, false, grigio).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(8))
            }, LinearLayout.LayoutParams(-1, -2))
        }
        for (s in c.rilievo.stanze) {
            elenco.addView(testo(listOf(s.piano, s.nome).filter { it.isNotEmpty() }.joinToString(", "), 18f, true, scuro).apply { setPadding(0, dp(12), 0, dp(6)) })
            var pareti = 0; var soffitti = 0
            s.voci.forEachIndexed { i, v ->
                divisore()
                if (v.tipo == Tipo.FOTO || v.tipo == Tipo.SCHIZZO) {
                    val mini = miniature.getOrPut(v.nome) {
                        BitmapFactory.decodeFile(File(Stato.cartellaFoto(this), v.nome).path, BitmapFactory.Options().apply { inSampleSize = if (v.tipo == Tipo.FOTO) 8 else 4 })
                    }
                    elenco.addView(ImageView(this).apply {
                        setImageBitmap(mini); contentDescription = v.etichetta(); scaleType = ImageView.ScaleType.FIT_START
                        setPadding(0, dp(8), 0, dp(8)); setOnClickListener { mostraFoto(s, i, v) }
                    }, LinearLayout.LayoutParams(-1, dp(120)))
                    return@forEachIndexed
                }
                val figlia = v.tipo == Tipo.DETRAZIONE || v.tipo == Tipo.DETRAZIONE_SOFFITTO
                val nome = when {
                    v.tipo == Tipo.PARETI -> v.etichetta().replaceFirst("Pareti", "Pareti ${++pareti}")
                    v.tipo.parete -> v.etichetta().replaceFirst("Parete", "Parete ${++pareti}")
                    v.tipo.soffitto -> v.etichetta().replaceFirst("Soffitto", "Soffitto ${++soffitti}")
                    v.tipo == Tipo.DETRAZIONE && v.nome.isNotEmpty() -> Rilievo.maiuscola(v.nome)
                    v.tipo == Tipo.NOTA -> v.parlato()
                    v.tipo.elenco || v.tipo == Tipo.PARETI -> v.etichetta()
                    else -> v.etichetta()
                }
                val valore = when (v.tipo) {
                    Tipo.NOTA -> ""
                    Tipo.PARETI, Tipo.PARASPIGOLI, Tipo.TAGLI, Tipo.ZOCCOLINI, Tipo.TRIM -> v.testo().replace('.', ',').replace("+", " + ").replace("*", " × ")
                    Tipo.SPALLA -> v.parlato().removePrefix("Spalla ")
                    else -> v.valori.joinToString(" × ") { Rilievo.virgola(it) }
                }
                elenco.addView(riga(nome, valore, figlia) { correggi(s, i, v) })
            }
        }
        if (!vuoto) scorri.post { scorri.fullScroll(View.FOCUS_DOWN) }
    }

    /** Tocca una misura per correggerla o eliminarla. */
    private fun correggi(s: Stanza, i: Int, v: Voce) {
        val campo = EditText(this).apply {
            setText(when {
                v.tipo == Tipo.NOTA -> if (v.titolo.isEmpty()) v.nome else "${v.titolo}: ${v.nome}"
                v.tipo == Tipo.PARETI -> v.valori.dropLast(1).joinToString(" + ") { Rilievo.virgola(it) } + " altezza " + Rilievo.virgola(v.valori.last())
                v.tipo.elenco -> v.valori.joinToString(" + ") { Rilievo.virgola(it) }
                else -> v.valori.joinToString(" per ") { Rilievo.virgola(it) }
            })
        }
        fun ancoraLi() = s in Stato.comandi.rilievo.stanze && s.voci.getOrNull(i) === v
        fun fatto(msg: String) { Stato.messaggio = msg; Stato.salva(this); disegna() }
        AlertDialog.Builder(this).setTitle(v.etichetta()).setView(campo)
            .setPositiveButton("Salva") { _, _ ->
                val scritto = campo.text.toString().trim()
                val nuova = when {
                    v.tipo == Tipo.NOTA -> if (v.titolo.isNotEmpty() && ':' in scritto) v.copy(titolo = scritto.substringBefore(':').trim(), nome = scritto.substringAfter(':').trim())
                        else v.copy(nome = scritto)
                    v.tipo == Tipo.PARETI || v.tipo.elenco -> v.copy(valori = Numeri.libere(Numeri.tokens(scritto).filterNot { it == "altezza" }) ?: emptyList())
                    else -> v.copy(valori = Numeri.misure(Numeri.tokens(scritto), "per") ?: emptyList())
                }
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
            .setMessage("Poi ti chiedo il nome e il piano. Il rilievo attuale viene cancellato dall'app. I file Excel già creati restano.")
            .setPositiveButton("Cancella e ricomincia") { _, _ ->
                miniature.clear(); Stato.nuovo(this); disegna()
                // Il titolo si detta subito; in alternativa si scrive nella casella.
                if (Stato.pronto) Stato.parla?.invoke(Comandi.CHIEDI_TITOLO) else accendi()
            }.setNegativeButton("Chiudi", null).show()
    }

    private fun mostraFoto(s: Stanza, i: Int, v: Voce) {
        val o = BitmapFactory.Options().apply { inSampleSize = 2 }
        val vista = ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeFile(File(Stato.cartellaFoto(this@MainActivity), v.nome).path, o)); adjustViewBounds = true
        }
        AlertDialog.Builder(this).setTitle("${v.etichetta()}, ${s.nome}").setView(vista)
            .setNeutralButton("Elimina") { _, _ ->
                if (s in Stato.comandi.rilievo.stanze && s.voci.getOrNull(i) === v) {
                    Stato.comandi.modifica { Stato.comandi.rilievo.elimina(s, i) }
                    Stato.messaggio = "${v.etichetta()}: eliminato"; Stato.salva(this); disegna()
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

    private var dopoPermesso: (() -> Unit)? = null

    /** Esegue l'azione quando c'è il permesso del microfono, chiedendolo se serve. */
    private fun conMicrofono(azione: () -> Unit) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { azione(); return }
        dopoPermesso = azione
        requestPermissions(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    private fun chiediEAvvia() = conMicrofono { proponiTaratura { avviaAscolto() } }

    override fun onRequestPermissionsResult(codice: Int, permessi: Array<String>, esiti: IntArray) {
        super.onRequestPermissionsResult(codice, permessi, esiti)
        val azione = dopoPermesso; dopoPermesso = null
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) azione?.invoke()
        else { Stato.messaggio = "Serve il permesso del microfono"; disegna() }
    }

    private companion object {
        const val FOTO = 7
        val CHIARO = Stile.CHIARO; val VERDE = Stile.VERDE; val GIALLO = Stile.GIALLO

        /** Frasi da leggere per la taratura: contengono le parole che servono in cantiere. */
        val FRASI = listOf(
            "Piano primo, stanza cucina, la parete è lunga quattro metri e venti.",
            "La finestra è larga uno e quaranta e alta due metri e dieci.",
            "Il soffitto del soggiorno è in cartongesso, misura cinque per tre e ottanta.",
            "Aggiungi una nota: la porta del bagno va sostituita prima dell'estate.",
            "Paraspigoli, zoccolini e tagli svedesi si misurano in metri lineari.",
            "Questa è la mia voce e in cantiere voglio che ascolti soltanto me.")
    }

    private fun avviaAscolto() {
        Stato.ascolto = true
        startForegroundService(Intent(this, AscoltoService::class.java))
        disegna()
    }
}
