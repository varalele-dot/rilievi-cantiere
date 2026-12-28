package it.rilievi.cantiere

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import java.util.Locale
import kotlin.concurrent.thread

/** Ascolta di continuo, anche a schermo spento. Tutto il riconoscimento avviene sul telefono. */
class AscoltoService : Service() {
    private val principale = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsPronto = false
    private var bip: ToneGenerator? = null
    private var sveglia: PowerManager.WakeLock? = null
    private var ciclo: Thread? = null
    private var avviato = false
    @Volatile private var attivo = false
    @Volatile private var muto = false
    private val inNota get() = Stato.comandi.inNota

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (avviato) return START_NOT_STICKY
        avviato = true
        attivo = true
        val canale = NotificationChannel("ascolto", "Ascolto del rilievo", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(canale)
        val apri = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "ascolto").setContentTitle("Rilievo in corso")
            .setContentText("L'app sta ascoltando").setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(apri).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(1, n)

        sveglia = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rilievi:ascolto")
        sveglia?.acquire(10 * 60 * 60 * 1000L)
        Stato.carica(this)
        mostra("Preparo il riconoscimento vocale…")

        bip = try { ToneGenerator(AudioManager.STREAM_MUSIC, 90) } catch (e: RuntimeException) { null }
        tts = TextToSpeech(this) { esito ->
            if (esito == TextToSpeech.SUCCESS) {
                val l = tts?.setLanguage(Locale.ITALY) ?: TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setSpeechRate(1.5f)
                ttsPronto = l >= TextToSpeech.LANG_AVAILABLE
            }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { muto = true }
            override fun onDone(id: String?) { riapri() }
            @Deprecated("Deprecated in Java") override fun onError(id: String?) { riapri() }
        })
        StorageService.unpack(this, "model-it", "model",
            { m -> if (attivo) { ciclo = thread { ascolta(m) } } else m.close() },
            { e -> mostra("Modello vocale non caricato: ${e.message}"); stopSelf() })
        return START_NOT_STICKY
    }

    private fun riapri() { principale.postDelayed({ muto = false }, 250) }

    private fun mostra(s: String) { Stato.messaggio = s; Stato.aggiorna?.invoke() }

    /** Mentre l'app parla il microfono viene ignorato, altrimenti sentirebbe se stessa. */
    private fun parla(s: String) {
        if (!ttsPronto) return
        muto = true
        if (tts?.speak(Numeri.perVoce(s), TextToSpeech.QUEUE_FLUSH, null, "r") != TextToSpeech.SUCCESS) muto = false
    }

    @SuppressLint("MissingPermission")
    private fun ascolta(modello: Model) {
        val hz = 16000
        var mic: AudioRecord? = null
        var comandi: Recognizer? = null
        var libero: Recognizer? = null
        var filtro: NoiseSuppressor? = null
        var eco: AcousticEchoCanceler? = null
        try {
            val parole = JSONArray(Comandi.vocabolario + "[unk]").toString()
            comandi = Recognizer(modello, hz.toFloat(), parole)
            libero = Recognizer(modello, hz.toFloat())
            val min = AudioRecord.getMinBufferSize(hz, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, hz, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, hz))
            check(mic.state == AudioRecord.STATE_INITIALIZED) { "microfono non disponibile" }
            if (NoiseSuppressor.isAvailable()) filtro = NoiseSuppressor.create(mic.audioSessionId)?.also { it.enabled = true }
            if (AcousticEchoCanceler.isAvailable()) eco = AcousticEchoCanceler.create(mic.audioSessionId)?.also { it.enabled = true }
            mic.startRecording()
            principale.post { if (attivo) { mostra("Ti ascolto"); parla("Ti ascolto") } }
            val buf = ShortArray(hz / 10)
            var eraMuto = false
            var eraNota = inNota
            while (attivo) {
                val n = mic.read(buf, 0, buf.size)
                check(n >= 0) { "errore del microfono" }
                if (muto) { eraMuto = true; continue }
                val nota = inNota
                val r = if (nota) libero else comandi
                if (eraMuto || eraNota != nota) { r.reset(); eraMuto = false; eraNota = nota }
                if (n > 0 && r.acceptWaveForm(buf, n)) {
                    val testo = JSONObject(r.result).optString("text").trim()
                    if (testo.isNotEmpty()) principale.post { if (attivo) sentita(testo) }
                }
            }
        } catch (e: Exception) {
            principale.post { mostra("Ascolto interrotto: ${e.message}"); stopSelf() }
        } finally {
            filtro?.release(); eco?.release(); mic?.release(); comandi?.close(); libero?.close(); modello.close()
        }
    }

    private fun sentita(testo: String) {
        val esiti = Stato.esegui(this, testo, true)
        if (esiti.isEmpty()) return
        // In attesa delle misure basta un segnale breve: il microfono resta aperto.
        if (esiti.last().bip) bip?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) else parla(Stato.messaggio)
        // Lascia il tempo di pronunciare la conferma prima di chiudere.
        if (esiti.any { it.fine }) { attivo = false; principale.postDelayed({ stopSelf() }, 5000) }
    }

    override fun onDestroy() {
        attivo = false
        Stato.ascolto = false
        tts?.shutdown()
        bip?.release()
        sveglia?.let { if (it.isHeld) it.release() }
        Stato.aggiorna?.invoke()
        super.onDestroy()
    }
}
