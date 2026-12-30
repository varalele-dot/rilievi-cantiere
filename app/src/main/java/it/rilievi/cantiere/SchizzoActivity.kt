package it.rilievi.cantiere

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

enum class Strumento { MATITA, GOMMA, TESTO }

/** Il foglio a quadretti da 5 millimetri su cui si disegna con il dito o la pennina. */
class FoglioView(c: Context) : View(c) {
    private sealed class Segno
    private class Tratto(val percorso: Path, val pennello: Paint) : Segno()
    private class Scritta(val testo: String, val x: Float, val y: Float, val pennello: Paint) : Segno()

    var strumento = Strumento.MATITA
    var colore = Color.BLACK
    var spessore = 3f * c.resources.displayMetrics.density
    var suTocco: (() -> Unit)? = null
    var suTesto: ((Float, Float) -> Unit)? = null

    private val segni = mutableListOf<Segno>()
    private var lucido: Bitmap? = null
    private var tela: Canvas? = null
    private var x0 = 0f; private var y0 = 0f; private var mx = 0f; private var my = 0f
    private var ora: Tratto? = null
    private val quadretti = Paint().apply { color = Color.parseColor("#DCE3E8"); strokeWidth = maxOf(1f, c.resources.displayMetrics.density * 0.6f) }
    // I punti per pollice reali dello schermo danno quadretti da 5 mm veri; se il telefono dichiara valori assurdi si usa la densità.
    private val passo = c.resources.displayMetrics.let { m -> (if (m.xdpi in 100f..900f) m.xdpi else m.densityDpi.toFloat()) / 25.4f * 5f }

    val vuoto get() = segni.isEmpty()

    override fun onSizeChanged(w: Int, h: Int, vw: Int, vh: Int) {
        if (w > 0 && h > 0) ridisegna()
    }

    private fun ridisegna() {
        val b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val t = Canvas(b)
        segni.forEach { disegna(it, t) }
        lucido?.recycle(); lucido = b; tela = t
        invalidate()
    }

    private fun disegna(s: Segno, t: Canvas) = when (s) {
        is Tratto -> t.drawPath(s.percorso, s.pennello)
        is Scritta -> s.testo.lines().forEachIndexed { i, r -> t.drawText(r, s.x, s.y + i * s.pennello.textSize * 1.2f, s.pennello) }
    }

    private fun foglio(t: Canvas) {
        t.drawColor(Color.WHITE)
        var x = passo; while (x < width) { t.drawLine(x, 0f, x, height.toFloat(), quadretti); x += passo }
        var y = passo; while (y < height) { t.drawLine(0f, y, width.toFloat(), y, quadretti); y += passo }
    }

    override fun onDraw(t: Canvas) {
        foglio(t)
        lucido?.let { t.drawBitmap(it, 0f, 0f, null) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                suTocco?.invoke()
                x0 = e.x; y0 = e.y; mx = x0; my = y0
                if (strumento == Strumento.TESTO) return true
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                    color = colore; strokeWidth = spessore
                    if (strumento == Strumento.GOMMA) {
                        strokeWidth = maxOf(spessore * 4, 20 * resources.displayMetrics.density)
                        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                    }
                }
                ora = Tratto(Path().apply { moveTo(x0, y0); lineTo(x0 + 0.1f, y0) }, p).also { segni.add(it); tela?.drawPath(it.percorso, p) }
            }
            MotionEvent.ACTION_MOVE -> ora?.let { s ->
                for (i in 0 until e.historySize) avanza(s, e.getHistoricalX(0, i), e.getHistoricalY(0, i))
                avanza(s, e.getX(0), e.getY(0))
            }
            MotionEvent.ACTION_UP -> {
                if (strumento == Strumento.TESTO && hypot(e.x - x0, e.y - y0) < 30 * resources.displayMetrics.density) { performClick(); suTesto?.invoke(x0, y0) }
                ora = null
            }
            MotionEvent.ACTION_CANCEL -> ora = null
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    private fun avanza(s: Tratto, x: Float, y: Float) {
        if (abs(x - x0) < 1 && abs(y - y0) < 1) return
        val nx = (x0 + x) / 2; val ny = (y0 + y) / 2
        s.percorso.quadTo(x0, y0, nx, ny)
        tela?.drawPath(Path().apply { moveTo(mx, my); quadTo(x0, y0, nx, ny) }, s.pennello)
        x0 = x; y0 = y; mx = nx; my = ny
    }

    fun scrivi(testo: String, x: Float, y: Float) {
        val d = resources.displayMetrics.density
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colore; textSize = 16 * d + spessore * 1.5f; typeface = Typeface.DEFAULT_BOLD }
        // Il testo va a capo da solo se arriva al bordo del foglio.
        val righe = mutableListOf<String>()
        for (paragrafo in testo.lines()) {
            var riga = ""
            for (parola in paragrafo.split(' ')) {
                val prova = if (riga.isEmpty()) parola else "$riga $parola"
                if (riga.isNotEmpty() && p.measureText(prova) > width - x - 8 * d) { righe.add(riga); riga = parola } else riga = prova
            }
            righe.add(riga)
        }
        val s = Scritta(righe.joinToString("\n"), x, y, p)
        segni.add(s); tela?.let { disegna(s, it) }; invalidate()
    }

    fun indietro() { if (segni.isNotEmpty()) { segni.removeAt(segni.size - 1); ridisegna() } }

    /** L'immagine con i quadretti, mai oltre 500 KB. Restituisce i byte e l'estensione. */
    fun immagine(): Pair<ByteArray, String> {
        val b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(b))
        var lato = 2000f
        while (true) {
            val k = minOf(1f, lato / maxOf(b.width, b.height))
            val r = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
            fun prova(f: Bitmap.CompressFormat, q: Int) = ByteArrayOutputStream().also { r.compress(f, q, it) }.toByteArray().takeIf { it.size <= MAX }
            prova(Bitmap.CompressFormat.PNG, 100)?.let { return it to "png" }
            for (q in intArrayOf(92, 85, 75)) prova(Bitmap.CompressFormat.JPEG, q)?.let { return it to "jpg" }
            lato *= 0.8f
        }
    }

    companion object { const val MAX = 500_000 }
}

/** Tutti i colori: in orizzontale la tinta, in verticale dal chiaro allo scuro. */
class TavolozzaView(c: Context, private val scelto: (Int) -> Unit) : View(c) {
    private val p = Paint()
    private val tinte = IntArray(13) { Color.HSVToColor(floatArrayOf(it * 30f % 360, 1f, 1f)) }

    override fun onDraw(t: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.shader = LinearGradient(0f, 0f, w, 0f, tinte, null, Shader.TileMode.CLAMP); t.drawRect(0f, 0f, w, h, p)
        p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(Color.WHITE, 0x00FFFFFF, 0x00000000, Color.BLACK), floatArrayOf(0f, 0.5f, 0.5f, 1f), Shader.TileMode.CLAMP); t.drawRect(0f, 0f, w, h, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        val x = (e.x / width).coerceIn(0f, 1f); val y = (e.y / height).coerceIn(0f, 1f)
        scelto(Color.HSVToColor(floatArrayOf(x * 359.9f, minOf(1f, y * 2), minOf(1f, (1 - y) * 2))))
        if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

class SchizzoActivity : Activity() {
    private val stile by lazy { Stile(this) }
    private lateinit var foglio: FoglioView
    private lateinit var pannello: LinearLayout
    private lateinit var campione: View
    private lateinit var strumenti: Button
    private val modi = mutableMapOf<Strumento, Button>()
    private var stanza = -1
    private var avviatoQui = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        stanza = intent.getIntExtra("stanza", -1)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val dp = stile::dp
        foglio = FoglioView(this).apply {
            contentDescription = "Foglio da disegno a quadretti"
            suTocco = { pannello.visibility = View.GONE }
            suTesto = { x, y -> chiediTesto(x, y) }
        }

        strumenti = piccolo("Matita") { pannello.visibility = if (pannello.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        val tasti = LinearLayout(this).apply {
            addView(strumenti, margine(0))
            addView(piccolo("Indietro") { pannello.visibility = View.GONE; foglio.indietro() }, margine(8))
            addView(piccolo("Fatto", Stile.VERDE) { salva() }, margine(8))
        }

        campione = View(this)
        val barra = SeekBar(this).apply {
            max = 29; progress = 2; contentDescription = "Spessore del tratto"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, u: Boolean) { foglio.spessore = (v + 1) * resources.displayMetrics.density; mostraScelta() }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        val scelte = LinearLayout(this)
        listOf(Strumento.MATITA to "Matita", Strumento.GOMMA to "Gomma", Strumento.TESTO to "Testo").forEachIndexed { i, (s, nome) ->
            val t = piccolo(nome) { usa(s) }; modi[s] = t
            scelte.addView(t, LinearLayout.LayoutParams(0, dp(46), 1f).apply { if (i > 0) leftMargin = dp(8) })
        }
        val pronti = LinearLayout(this)
        listOf("#000000" to "nero", "#D32F2F" to "rosso", "#1565C0" to "blu", "#2E7D32" to "verde", "#EF6C00" to "arancione", "#7B1FA2" to "viola", "#6D4C41" to "marrone", "#757575" to "grigio").forEach { (x, nome) ->
            pronti.addView(View(this).apply {
                contentDescription = nome
                background = GradientDrawable().apply { setColor(Color.parseColor(x)); cornerRadius = dp(8).toFloat(); setStroke(dp(1), Color.parseColor("#6E7477")) }
                setOnClickListener { colora(Color.parseColor(x)) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) })
        }
        pannello = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; isClickable = true
            background = stile.piastra("#E8EAEA", "#D3D6D6", "#A9AEB0", 14); setPadding(dp(14), dp(12), dp(14), dp(14))
            fun riga(v: View, alto: Int = -2) = addView(v, LinearLayout.LayoutParams(-1, alto).apply { topMargin = dp(8) })
            riga(scelte)
            addView(scritta("Spessore del tratto"))
            riga(LinearLayout(this@SchizzoActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(barra, LinearLayout.LayoutParams(0, dp(40), 1f))
                addView(FrameLayout(this@SchizzoActivity).apply { addView(campione) }, LinearLayout.LayoutParams(dp(40), dp(40)))
            })
            addView(scritta("Colore: tocca un quadratino o scegli dalla tavolozza"))
            riga(pronti)
            riga(TavolozzaView(this@SchizzoActivity) { colora(it) }.apply { contentDescription = "Tavolozza con tutti i colori" }, dp(110))
        }

        setContentView(FrameLayout(this).apply {
            addView(foglio, FrameLayout.LayoutParams(-1, -1))
            addView(tasti, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(40); rightMargin = dp(10) })
            addView(pannello, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(94); leftMargin = dp(10); rightMargin = dp(10) })
        })
        usa(Strumento.MATITA)
    }

    override fun onWindowFocusChanged(c: Boolean) {
        super.onWindowFocusChanged(c)
        @Suppress("DEPRECATION")
        if (c) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    private fun margine(n: Int) = LinearLayout.LayoutParams(-2, stile.dp(46)).apply { leftMargin = stile.dp(n) }

    private fun piccolo(s: String, t: Stile.Tinta = Stile.CHIARO, azione: () -> Unit) =
        stile.tasto(s, null, t, 46, azione).apply { setPadding(stile.dp(12), 0, stile.dp(12), stile.dp(5)); textSize = 14f }

    private fun scritta(s: String) = TextView(this).apply { text = s; textSize = 14f; setTextColor(Color.parseColor("#1D2022")); setPadding(0, stile.dp(12), 0, 0) }

    private fun usa(s: Strumento) {
        foglio.strumento = s
        modi.forEach { (k, t) -> t.background = stile.rilievo(if (k == s) Stile.GIALLO else Stile.CHIARO, 12, 5); t.setPadding(0, 0, 0, stile.dp(5)) }
        mostraScelta()
    }

    private fun colora(c: Int) { foglio.colore = c; if (foglio.strumento == Strumento.GOMMA) usa(Strumento.MATITA) else mostraScelta() }

    private fun mostraScelta() {
        strumenti.text = when (foglio.strumento) { Strumento.MATITA -> "Matita"; Strumento.GOMMA -> "Gomma"; Strumento.TESTO -> "Testo" }
        val lato = maxOf(foglio.spessore.toInt(), 2)
        campione.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(foglio.colore) }
        campione.layoutParams = FrameLayout.LayoutParams(lato, lato, Gravity.CENTER)
        // Un pallino del colore scelto accanto al nome dello strumento.
        val pallino = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(if (foglio.strumento == Strumento.GOMMA) Color.WHITE else foglio.colore)
            setStroke(stile.dp(1), Color.parseColor("#6E7477")); setBounds(0, 0, stile.dp(14), stile.dp(14))
        }
        strumenti.setCompoundDrawables(pallino, null, null, null); strumenti.compoundDrawablePadding = stile.dp(6)
    }

    /** Testo scritto con la tastiera oppure dettato. */
    private fun chiediTesto(x: Float, y: Float) {
        val campo = EditText(this).apply { hint = "Scrivi, oppure premi Detta"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        val stato = TextView(this).apply { textSize = 14f; setPadding(0, stile.dp(8), 0, 0) }
        val detta = piccolo("Detta", Stile.GIALLO) {
            if (Stato.dettatura != null) return@piccolo
            if (!Stato.ascolto) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { stato.text = "Prima avvia il microfono dalla schermata principale"; return@piccolo }
                Stato.ascolto = true; avviatoQui = true
                startForegroundService(Intent(this, AscoltoService::class.java))
                stato.text = "Preparo il microfono, poi parla…"
            } else stato.text = "Ti ascolto…"
            Stato.dettatura = { f ->
                val c = campo.text.toString().trim()
                campo.setText(if (c.isEmpty()) Rilievo.maiuscola(f.testo) else "$c ${f.testo}"); campo.setSelection(campo.text.length)
                stato.text = "Ti ascolto…"
            }
        }
        val corpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(stile.dp(20), stile.dp(12), stile.dp(20), 0)
            addView(campo); addView(detta, LinearLayout.LayoutParams(-1, stile.dp(46)).apply { topMargin = stile.dp(8) }); addView(stato)
        }
        val d = AlertDialog.Builder(this).setTitle("Testo sullo schizzo").setView(corpo)
            .setPositiveButton("Inserisci") { _, _ ->
                val t = campo.text.toString().trim()
                if (t.isNotEmpty()) { foglio.scrivi(t, x, y); usa(Strumento.MATITA) }
            }.setNegativeButton("Chiudi", null).create()
        d.setOnDismissListener { fineDettatura() }
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
    }

    private fun fineDettatura() {
        Stato.dettatura = null
        if (avviatoQui) { avviatoQui = false; stopService(Intent(this, AscoltoService::class.java)) }
    }

    private fun salva() {
        if (foglio.vuoto) { Stato.messaggio = "Schizzo vuoto, non salvato"; finish(); return }
        try {
            val (dati, tipo) = foglio.immagine()
            val nome = "schizzo-${System.currentTimeMillis()}.$tipo"
            File(Stato.cartellaFoto(this), nome).writeBytes(dati)
            if (Stato.comandi.aggiungiSchizzo(stanza, nome)) {
                Stato.salva(this); Stato.messaggio = "Schizzo aggiunto a ${Stato.comandi.rilievo.stanze[stanza].nome}"
            } else Stato.messaggio = "Schizzo non salvato: la stanza non c'è più"
        } catch (e: Exception) { Stato.messaggio = "Schizzo non salvato: ${e.message}" }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (pannello.visibility == View.VISIBLE) { pannello.visibility = View.GONE; return }
        if (foglio.vuoto) { finish(); return }
        AlertDialog.Builder(this).setTitle("Salvare lo schizzo?")
            .setPositiveButton("Salva") { _, _ -> salva() }
            .setNeutralButton("Butta via") { _, _ -> finish() }
            .setNegativeButton("Continua a disegnare", null).show()
    }

    override fun onDestroy() { fineDettatura(); super.onDestroy() }
}
