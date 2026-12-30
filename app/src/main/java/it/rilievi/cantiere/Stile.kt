package it.rilievi.cantiere

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.Button

/** L'aspetto comune a tutte le schermate: sfondo grigio chiaro e pulsanti in rilievo. */
class Stile(private val c: Context) {
    /** Colori di un pulsante in rilievo: sopra, sotto, bordo inferiore, scritta. */
    class Tinta(val alto: String, val basso: String, val spessore: String, val scritta: String)

    fun dp(n: Int) = (n * c.resources.displayMetrics.density).toInt()

    fun piastra(alto: String, basso: String, bordo: String, raggio: Int) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor(alto), Color.parseColor(basso))).apply {
            cornerRadius = dp(raggio).toFloat(); setStroke(maxOf(1, dp(1)), Color.parseColor(bordo))
        }

    /** Sfondo con spessore visibile, che si abbassa quando il pulsante è premuto. */
    fun rilievo(t: Tinta, raggio: Int, spessore: Int): Drawable {
        val bordo = dp(spessore)
        fun faccia(sopra: Int, sotto: Int) = LayerDrawable(arrayOf<Drawable>(
            piastra(t.spessore, t.spessore, t.spessore, raggio), piastra(t.alto, t.basso, t.spessore, raggio))).apply {
            setLayerInset(0, 0, sopra, 0, 0); setLayerInset(1, 0, sopra, 0, sotto)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), faccia(bordo - dp(1), dp(1)))
            addState(intArrayOf(), faccia(0, bordo))
        }
    }

    fun tasto(s: String, disegno: Drawable?, t: Tinta, alto: Int, azione: () -> Unit) = Button(c).apply {
        val tondo = alto > 100
        background = rilievo(t, if (tondo) alto / 2 else 12, if (tondo) 7 else 5)
        stateListAnimator = null
        text = s; isAllCaps = false; textSize = 15f; setTextColor(Color.parseColor(t.scritta)); setTypeface(typeface, Typeface.BOLD)
        minHeight = dp(alto); minimumHeight = dp(alto); minWidth = 0; minimumWidth = 0; maxLines = 1
        setPadding(0, dp(if (disegno == null) 0 else 7), 0, dp(if (disegno == null) 5 else 9))
        if (disegno != null) { setCompoundDrawables(null, disegno, null, null); compoundDrawablePadding = dp(1) }
        setOnClickListener { azione() }
    }

    fun icona(id: Int, lato: Int = 26): Drawable? = c.getDrawable(id)?.apply { setBounds(0, 0, dp(lato), dp(lato)) }

    companion object {
        val CHIARO = Tinta("#FAFBFB", "#D9DDDD", "#6E7477", "#1D2022")
        val VERDE = Tinta("#2C8A52", "#1A6B3B", "#0B3F20", "#FFFFFF")
        val GIALLO = Tinta("#FFD34D", "#F0AB00", "#946D00", "#1D2022")
    }
}
