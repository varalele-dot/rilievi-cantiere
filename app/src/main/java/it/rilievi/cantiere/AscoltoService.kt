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
import org.vosk.Model
import org.vosk.SpeakerModel
import org.vosk.android.StorageService
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread

/** Ascolta di continuo, anche a schermo spento. Tutto il riconoscimento avviene sul telefono. */
class AscoltoService : Service() {
    private val principale = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsPronto = false
    private var daDire: String? = null
    private var bip: ToneGenerator? = null
    private var sveglia: PowerManager.WakeLock? = null
    private var ciclo: Thread? = null
    private var avviato = false
    @Volatile private var attivo = false
    @Volatile private var muto = false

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
        Stato.parla = { parla(it) }
        mostra("Preparo il riconoscimento vocale…")

        bip = try { ToneGenerator(AudioManager.STREAM_MUSIC, 90) } catch (e: RuntimeException) { null }
        tts = TextToSpeech(this) { esito ->
            if (esito == TextToSpeech.SUCCESS) {
                val l = tts?.setLanguage(Locale.ITALY) ?: TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setSpeechRate(1.5f)
                ttsPronto = l >= TextToSpeech.LANG_AVAILABLE
                val s = daDire; daDire = null
                if (ttsPronto && s != null && attivo) parla(s)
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
        // Appena avviata, la voce può metterci un attimo: la frase si dice appena è pronta.
        if (!ttsPronto) { daDire = s; return }
        muto = true
        if (tts?.speak(Numeri.perVoce(s).replace("Trim-L", "Trimmel"), TextToSpeech.QUEUE_FLUSH, null, "r") != TextToSpeech.SUCCESS) muto = false
    }

    /** Il modello del timbro sta nell'app compresso: la prima volta si copia in memoria. */
    private fun modelloTimbro(): SpeakerModel? = try {
        val d = File(filesDir, "model-spk"); val fatto = File(d, "fatto")
        if (!fatto.exists()) {
            d.mkdirs()
            for (n in assets.list("model-spk").orEmpty()) assets.open("model-spk/$n").use { i -> File(d, n).outputStream().use { i.copyTo(it) } }
            fatto.writeText("ok")
        }
        SpeakerModel(d.path)
    } catch (e: Exception) { null }

    @SuppressLint("MissingPermission")
    private fun ascolta(modello: Model) {
        val hz = 16000
        var mic: AudioRecord? = null
        var timbro: SpeakerModel? = null
        var orecchio: Orecchio? = null
        var filtro: NoiseSuppressor? = null
        var eco: AcousticEchoCanceler? = null
        try {
            timbro = modelloTimbro()
            orecchio = Orecchio(modello, timbro, hz)
            val min = AudioRecord.getMinBufferSize(hz, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, hz, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, hz * 2))
            check(mic.state == AudioRecord.STATE_INITIALIZED) { "microfono non disponibile" }
            if (NoiseSuppressor.isAvailable()) filtro = NoiseSuppressor.create(mic.audioSessionId)?.also { it.enabled = true }
            if (AcousticEchoCanceler.isAvailable()) eco = AcousticEchoCanceler.create(mic.audioSessionId)?.also { it.enabled = true }
            mic.startRecording()
            principale.post { if (attivo) pronto() }
            val buf = ShortArray(hz / 10)
            var eraMuto = false
            while (attivo) {
                val n = mic.read(buf, 0, buf.size)
                check(n >= 0) { "errore del microfono" }
                val frasi = if (muto) { if (eraMuto) emptyList() else { eraMuto = true; orecchio.azzera() } }
                    else {
                        val prima = if (eraMuto) { eraMuto = false; orecchio.azzera() } else emptyList()
                        prima + orecchio.senti(buf, n, Stato.comandi.libero != null || Stato.dettatura != null)
                    }
                for (f in frasi) principale.post { if (attivo) sentita(f) }
            }
        } catch (e: Exception) {
            principale.post { mostra("Ascolto interrotto: ${e.message}"); stopSelf() }
        } finally {
            filtro?.release(); eco?.release(); mic?.release(); orecchio?.close(); timbro?.close(); modello.close()
        }
    }

    private fun pronto() {
        Stato.pronto = true
        if (Stato.dettatura != null) { mostra("Ti ascolto"); return }
        val s = Stato.comandi.domanda() ?: "Ti ascolto"
        mostra(s); parla(s)
    }

    private fun sentita(f: Orecchio.Frase) {
        Stato.dettatura?.let { it(f); return }
        if (Stato.soloMiaVoce(this) && !Stato.custode.riconosce(f)) {
            Stato.sentito = "un'altra voce, ignorata"; Stato.aggiorna?.invoke()
            return
        }
        val esiti = Stato.esegui(this, f.testo, true)
        if (esiti.isEmpty()) return
        // Mentre detti le misure basta un segnale breve: il microfono resta aperto.
        if (esiti.all { it.bip }) bip?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        else parla(if (esiti.any { it.fine || it.foto || it.schizzo }) Stato.messaggio else esiti.filterNot { it.bip }.joinToString(". ") { it.risposta })
        // Lascia il tempo di pronunciare la conferma prima di chiudere.
        if (esiti.any { it.fine }) { attivo = false; Stato.pronto = false; Stato.inChiusura = true; principale.postDelayed({ stopSelf() }, 5000) }
    }

    override fun onDestroy() {
        attivo = false
        Stato.ascolto = false; Stato.pronto = false; Stato.inChiusura = false; Stato.parla = null
        tts?.shutdown()
        bip?.release()
        sveglia?.let { if (it.isHeld) it.release() }
        Stato.aggiorna?.invoke()
        super.onDestroy()
    }
}
