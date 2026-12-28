package it.rilievi.cantiere

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var messaggio: TextView
    private lateinit var sentito: TextView
    private lateinit var avvia: Button
    private lateinit var condividi: Button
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
            addView(fila(bottone("Annulla") { Stato.esegui(this@MainActivity, "annulla", false) },
                bottone("Crea Excel") { Stato.messaggio = Stato.esporta(this@MainActivity); disegna() }))
            addView(fila(condividi, bottone("Nuovo rilievo") { nuovo() }))
            addView(scritto)
            addView(scorri, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(pagina)
    }

    override fun onResume() { super.onResume(); Stato.aggiorna = { disegna() }; disegna() }
    override fun onPause() { Stato.aggiorna = null; super.onPause() }

    private fun testo(s: String, dim: Float, grassetto: Boolean) = TextView(this).apply {
        text = s; textSize = dim; setTextColor(Color.BLACK); setPadding(0, dp(6), 0, dp(6))
        if (grassetto) setTypeface(typeface, Typeface.BOLD)
    }

    private fun bottone(s: String, azione: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 16f; minHeight = dp(52); setOnClickListener { azione() }
    }

    private fun fila(a: View, b: View) = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        addView(a, LinearLayout.LayoutParams(0, -2, 1f)); addView(b, LinearLayout.LayoutParams(0, -2, 1f))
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
                    else v.copy(valori = Numeri.misure(scritto.lowercase().split(Regex("\\s+")), "per") ?: emptyList())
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
                ferma(); Stato.comandi.nuovoRilievo(); Stato.salva(this)
                Stato.ultimoFile = null; Stato.sentito = ""; Stato.messaggio = "Premi Avvia rilievo"; disegna()
            }.setNegativeButton("Chiudi", null).show()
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

    private fun avviaAscolto() {
        Stato.ascolto = true
        startForegroundService(Intent(this, AscoltoService::class.java))
        disegna()
    }
}
