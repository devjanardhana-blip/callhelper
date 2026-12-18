package com.callhelper

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Telephony
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import java.util.Locale

/**
 * Runs quietly in the background.
 *
 * With headphones ON, when a call comes in:
 *   - Tells you who is calling (and if it is an important person or an unknown number).
 *   - "answer"                    -> picks up
 *   - "reject"                    -> cuts the call, no SMS
 *   - "I'm busy" / "call you back" / "I'm driving" / "I'm in a meeting"
 *                                 -> cuts the call, sends a polite SMS, and reminds you to call back
 *   - "message I'm on the bus"    -> cuts the call and sends exactly "I'm on the bus"
 * Also reads new SMS aloud, and gives a summary when you take the headphones off.
 *
 * During class time (if switched on in Settings), calls are cut and a polite SMS is sent
 * automatically, with or without headphones. Important people still ring.
 */
class CallHelperService : Service() {

    companion object {
        const val CHANNEL_ID = "call_helper"
        const val NOTIFICATION_ID = 1
        private const val SUMMARY_ID = 3
        private const val CLASS_NOTE_ID = 4

        @Volatile var isRunning = false
        @Volatile var headphonesOn = false

        private val ANSWER_WORDS = setOf("answer", "accept", "pick", "yes", "attend", "receive")
        private val REJECT_WORDS = setOf("reject", "decline", "cut", "no")
        private val MESSAGE_WORDS = listOf("message", "msg", "text")

        /** Reason phrases -> which SMS to send. First match wins. */
        private val REASONS = listOf(
            Prefs.MSG_DRIVING to listOf("driving", "drive"),
            Prefs.MSG_MEETING to listOf("meeting", "class", "lecture"),
            Prefs.MSG_BUSY to listOf("important work", "some work", "busy", "working"),
            Prefs.MSG_CALLBACK to listOf("call you back", "call back", "call you later", "call later", "later", "after some time")
        )

        private const val MAX_TRIES = 6
    }

    private lateinit var audio: AudioManager
    private lateinit var telecom: TelecomManager
    private val handler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null

    private var receiversRegistered = false
    private var ringing = false          // an incoming call is ringing
    private var inCall = false           // you are talking on a call
    private var helping = false          // we are listening for your command
    private var handled = false          // this call was already answered / cut by us
    private var callerNumber: String? = null
    private var callerName: String? = null
    private var tries = 0
    private var ringMuted = false

    /** What happened to calls while headphones were on (for the summary). */
    private val sessionLog = mutableListOf<String>()

    private val startHelping = Runnable { beginHelping() }

    // ======================================================================
    // Listening to the phone
    // ======================================================================

    private val phoneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
            @Suppress("DEPRECATION")
            val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)

            when (state) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    if (!number.isNullOrBlank()) callerNumber = number
                    if (!ringing) {
                        ringing = true
                        handled = false
                        // Android sends this twice (the second time with the number), so wait a moment.
                        handler.postDelayed(startHelping, 800)
                    }
                }
                TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                    if (ringing && !handled) {
                        handled = true
                        log("${who()} - you answered")
                    }
                    inCall = true
                    endRinging()
                }
                else -> { // IDLE
                    if (ringing && !handled) log("${who()} - missed")
                    inCall = false
                    endRinging()
                }
            }
        }
    }

    private val smsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!headphonesOn || ringing || inCall) return
            if (!Prefs.on(this@CallHelperService, Prefs.READ_SMS)) return
            val parts = try {
                Telephony.Sms.Intents.getMessagesFromIntent(intent)
            } catch (e: Exception) {
                null
            } ?: return
            if (parts.isEmpty()) return
            val from = parts[0].originatingAddress ?: ""
            val body = parts.joinToString("") { it.messageBody ?: "" }
            val sender = lookupName(from) ?: from.ifEmpty { "unknown sender" }
            say("New message from $sender. $body", queue = true)
        }
    }

    /** Headphones connected / disconnected. */
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = headphonesChanged()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = headphonesChanged()
    }

    private fun headphonesChanged() {
        val now = headphonesConnected()
        if (now == headphonesOn) return
        headphonesOn = now
        updateNotification()
        if (now) {
            sessionLog.clear()
            handler.postDelayed({ if (headphonesOn) say("Call Helper is on.") }, 1500)
        } else {
            if (helping) finishHelping()   // phone keeps ringing normally
            showSummary()
        }
    }

    // ======================================================================
    // Service start / stop
    // ======================================================================

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        telecom = getSystemService(TELECOM_SERVICE) as TelecomManager
        setUpVoice()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            goForeground()
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!receiversRegistered) {
            register(phoneReceiver, TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            register(smsReceiver, Telephony.Sms.Intents.SMS_RECEIVED_ACTION)
            audio.registerAudioDeviceCallback(deviceCallback, handler)
            receiversRegistered = true
        }
        isRunning = true
        return START_STICKY
    }

    private fun register(r: BroadcastReceiver, action: String) {
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
        else registerReceiver(r, filter)
    }

    override fun onDestroy() {
        endRinging()
        if (receiversRegistered) {
            unregisterReceiver(phoneReceiver)
            unregisterReceiver(smsReceiver)
            audio.unregisterAudioDeviceCallback(deviceCallback)
            receiversRegistered = false
        }
        tts?.shutdown()
        tts = null
        isRunning = false
        headphonesOn = false
        super.onDestroy()
    }

    // ======================================================================
    // Notifications
    // ======================================================================

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (headphonesOn) "Call Helper is ON" else "Call Helper is sleeping"
        var text = if (headphonesOn) {
            "Headphones connected. Say \"answer\", \"reject\" or a reason when a call comes."
        } else {
            "It switches on by itself when you connect headphones."
        }
        if (Prefs.on(this, Prefs.CLASS_ON)) text += " Class mode is set."
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Call Helper", NotificationManager.IMPORTANCE_LOW)
        )
        headphonesOn = headphonesConnected()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun log(line: String) {
        if (headphonesOn) sessionLog.add(line)
    }

    /** "While your headphones were on: 3 calls" */
    private fun showSummary() {
        if (sessionLog.isEmpty() || !Prefs.on(this, Prefs.SUMMARY)) {
            sessionLog.clear()
            return
        }
        val count = sessionLog.size
        val title = "While your headphones were on: $count call" + if (count > 1) "s" else ""
        val body = sessionLog.joinToString("\n")
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle(title)
            .setContentText(sessionLog.first())
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(SUMMARY_ID, n)
        sessionLog.clear()
    }

    private fun classNote(text: String) {
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle("Class mode")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(CLASS_NOTE_ID, n)
    }

    // ======================================================================
    // Talking in the headphones
    // ======================================================================

    private fun setUpVoice() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("en", "IN")
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        handler.post { afterSpeaking(utteranceId) }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        handler.post { afterSpeaking(utteranceId) }
                    }
                })
                ttsReady = true
            }
        }
    }

    private fun afterSpeaking(id: String?) {
        when (id) {
            "ask" -> listen()
            "auto_answer" -> if (helping) answerCall()
        }
    }

    private fun say(text: String, id: String = "info", queue: Boolean = false) {
        if (ttsReady) {
            tts?.speak(text, if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, id)
        } else {
            afterSpeaking(id)
        }
    }

    // ======================================================================
    // Main flow when a call rings
    // ======================================================================

    private fun beginHelping() {
        if (!ringing || helping || handled) return
        if (!hasPermission(Manifest.permission.ANSWER_PHONE_CALLS)) return

        callerName = lookupName(callerNumber)
        val important = Prefs.isImportant(this, callerName)

        // CLASS MODE: cut and reply automatically (headphones or not). Important people still ring.
        if (Prefs.isClassTimeNow(this) && !important) {
            val sent = rejectCall(Prefs.MSG_CLASS, fromClassMode = true)
            classNote(
                if (sent) "Call from ${who()} was cut and a polite SMS was sent. Reminder set for after class."
                else "Call from ${who()} was cut during class (no SMS sent)."
            )
            return
        }

        // Everything below only works with headphones on.
        if (!headphonesConnected()) return
        if (!hasPermission(Manifest.permission.RECORD_AUDIO)) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return

        helping = true
        tries = 0
        muteRing(true)

        // IMPORTANT PERSON with auto pick-up.
        if (important && Prefs.on(this, Prefs.AUTO_ANSWER_IMPORTANT)) {
            say("Important call from $callerName. Picking up.", "auto_answer")
            return
        }

        val intro = when {
            important -> "Important call from $callerName."
            callerName != null -> "Call from $callerName."
            callerNumber.isNullOrBlank() -> "Call from a private number."
            else -> "Unknown number calling. ${spellOut(callerNumber!!)}."
        }
        say("$intro Say answer, reject, or a reason.", "ask")
    }

    private fun listen() {
        if (!helping) return
        recognizer?.destroy()

        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (!decide(results, final = true)) tryAgain()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                decide(partialResults, final = false)
            }
            override fun onError(error: Int) { tryAgain() }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        r.startListening(intent)
    }

    /** Works out what you said. Returns true if it did something. */
    private fun decide(bundle: Bundle?, final: Boolean): Boolean {
        if (!helping) return true
        val heard = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        if (heard.isEmpty()) return false
        val best = heard[0]
        val sentence = " " + heard.joinToString(" ")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z]+"), " ")
            .trim() + " "
        val words = sentence.split(" ").filter { it.isNotEmpty() }.toSet()

        // 1. "message I'm on the bus" -> send your own words. Wait for the full sentence.
        val msgWord = MESSAGE_WORDS.firstOrNull { sentence.contains(" $it ") }
        if (msgWord != null) {
            if (!final) return false
            val own = textAfter(best, msgWord)
            if (own.isBlank()) return false
            rejectCall(null, ownText = own.replaceFirstChar { it.uppercase() })
            return true
        }

        // 2. A reason -> cut the call and send that polite SMS.
        val reasonKey = REASONS.firstOrNull { (_, phrases) ->
            phrases.any { sentence.contains(" $it ") }
        }?.first
        if (reasonKey != null) {
            rejectCall(reasonKey)
            return true
        }

        // 3. answer / 4. reject
        return when {
            words.any { it in ANSWER_WORDS } -> { answerCall(); true }
            words.any { it in REJECT_WORDS } -> { rejectCall(null); true }
            else -> false
        }
    }

    private fun textAfter(text: String, word: String): String {
        val i = text.lowercase(Locale.ROOT).indexOf(word)
        if (i < 0) return ""
        return text.substring(i + word.length).trim().trimStart(':', ',', '-', '.').trim()
    }

    private fun tryAgain() {
        if (!helping) return
        tries++
        if (tries < MAX_TRIES) handler.postDelayed({ listen() }, 300)
        else finishHelping()
    }

    // ======================================================================
    // Actions
    // ======================================================================

    @SuppressLint("MissingPermission")
    private fun answerCall() {
        handled = true
        log("${who()} - answered by voice")
        finishHelping()
        try {
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
        } catch (e: SecurityException) { }
    }

    /**
     * Cuts the call. If [reasonKey] or [ownText] is given, also sends an SMS and sets a reminder.
     * Returns true if an SMS was sent.
     */
    @SuppressLint("MissingPermission")
    private fun rejectCall(reasonKey: String?, ownText: String? = null, fromClassMode: Boolean = false): Boolean {
        handled = true
        val number = callerNumber
        val name = who()
        finishHelping()
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                @Suppress("DEPRECATION")
                telecom.endCall()
            } catch (e: SecurityException) { }
        }

        val body = ownText ?: reasonKey?.let { Prefs.text(this, it) }
        if (body == null) {
            log("$name - you cut the call")
            return false
        }

        // Unknown numbers: no SMS (if that setting is on).
        val unknown = callerName == null
        if (unknown && Prefs.on(this, Prefs.NO_SMS_UNKNOWN)) {
            log("$name - cut, no SMS (unknown number)")
            if (!fromClassMode) say("Call cut. No message sent to unknown number.")
            return false
        }

        val sent = sendSms(number, Prefs.smsText(this, body))
        if (!sent) {
            log("$name - cut, SMS could not be sent")
            if (!fromClassMode) say("Call cut. I could not send the message.")
            return false
        }

        // Reminder to call back.
        var reminderNote = ""
        val minutes = Prefs.reminderMinutes(this)
        if (number != null) {
            if (fromClassMode) {
                Prefs.classEndMillis(this)?.let { ReminderReceiver.schedule(this, name, number, it) }
            } else if (minutes > 0) {
                ReminderReceiver.schedule(this, name, number, System.currentTimeMillis() + minutes * 60_000L)
                reminderNote = " I will remind you in $minutes minutes."
            }
        }
        log("$name - cut, SMS sent" + if (fromClassMode) " (class mode)" else "")
        if (!fromClassMode) say("Call cut. Message sent.$reminderNote")
        return true
    }

    private fun sendSms(number: String?, message: String): Boolean {
        if (number.isNullOrBlank()) return false
        if (!hasPermission(Manifest.permission.SEND_SMS)) return false
        return try {
            val sms: SmsManager = if (Build.VERSION.SDK_INT >= 31) {
                getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            sms.sendMultipartTextMessage(number, null, sms.divideMessage(message), null, null)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun finishHelping() {
        helping = false
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        muteRing(false)
    }

    private fun endRinging() {
        handler.removeCallbacks(startHelping)
        ringing = false
        callerNumber = null
        callerName = null
        finishHelping()
    }

    // ======================================================================
    // Small helpers
    // ======================================================================

    private fun who(): String =
        callerName ?: lookupName(callerNumber) ?: callerNumber ?: "Private number"

    private fun headphonesConnected(): Boolean {
        val types = mutableSetOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_USB_HEADSET
        )
        if (Build.VERSION.SDK_INT >= 31) types.add(AudioDeviceInfo.TYPE_BLE_HEADSET)
        return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in types }
    }

    private fun muteRing(mute: Boolean) {
        if (mute == ringMuted) return
        try {
            audio.adjustStreamVolume(
                AudioManager.STREAM_RING,
                if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE,
                0
            )
            ringMuted = mute
        } catch (e: SecurityException) { }
    }

    private fun lookupName(number: String?): String? {
        if (number.isNullOrBlank()) return null
        if (!hasPermission(Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) {
            null
        }
    }

    private fun spellOut(number: String): String =
        number.filter { it.isDigit() }.toCharArray().joinToString(" ")

    private fun hasPermission(p: String) =
        checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
}
