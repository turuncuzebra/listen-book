package com.umay.pdfreader.tts

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Microsoft Edge'in ücretsiz çevrimiçi neural TTS servisi (API anahtarı gerekmez).
 * İnternet yoksa ya da servis hata verirse TtsManager yerleşik Android sesine düşer.
 */
object EdgeTts {

    private const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    private const val SEC_MS_GEC_VERSION = "2-143.0.3650.75"
    private const val BASE =
        "speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"
    private const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"

    const val VOICE_TR_FEMALE = "tr-TR-EmelNeural"
    const val VOICE_TR_MALE = "tr-TR-AhmetNeural"
    const val VOICE_MULTI = "en-US-EmmaMultilingualNeural"
    const val VOICE_AR_MALE = "ar-SA-HamedNeural"
    const val VOICE_AR_FEMALE = "ar-SA-ZariyahNeural"

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .build()

    private fun hasActiveNetwork(): Boolean = try {
        NetworkInterface.getNetworkInterfaces().toList().any { ni ->
            ni.isUp && !ni.isLoopback && ni.inetAddresses.toList().any { !it.isLoopbackAddress }
        }
    } catch (_: Throwable) {
        true
    }

    private fun dateToString(): String {
        val fmt = SimpleDateFormat(
            "EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'",
            Locale.ENGLISH
        )
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun clean(text: String): String = buildString {
        for (ch in text) {
            val c = ch.code
            when {
                c in 0..8 || c in 11..12 || c in 14..31 -> append(' ')
                ch == '&' -> append("&amp;")
                ch == '<' -> append("&lt;")
                ch == '>' -> append("&gt;")
                ch == '"' -> append("&quot;")
                ch == '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }

    /** Metni mp3 dosyasına çevirir. @param ratePct 0, -25, +25 … */
    @Throws(Exception::class)
    suspend fun synthesize(
        text: String,
        voice: String,
        ratePct: Int,
        pitchRatio: Float,
        outFile: File
    ): File {
        if (!hasActiveNetwork()) throw java.io.IOException("Aktif internet yok")
        val connectionId = UUID.randomUUID().toString().replace("-", "")
        val requestId = UUID.randomUUID().toString().replace("-", "")
        val url = "wss://$BASE" +
            "?TrustedClientToken=$TRUSTED_CLIENT_TOKEN" +
            "&ConnectionId=$connectionId" +
            "&Sec-MS-GEC=${EdgeToken.generateV2()}" +
            "&Sec-MS-GEC-Version=$SEC_MS_GEC_VERSION"

        val rate = if (ratePct >= 0) "+$ratePct%" else "$ratePct%"
        val pitchHz = ((pitchRatio - 1f) * 100f).toInt().coerceIn(-50, 50)
        val pitch = if (pitchHz >= 0) "+${pitchHz}Hz" else "${pitchHz}Hz"
        val lang = voice.split('-').take(2).joinToString("-").ifBlank { "tr-TR" }
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' " +
            "xml:lang='$lang'><voice name='$voice'>" +
            "<prosody pitch='$pitch' rate='$rate' volume='+0%'>${clean(text)}</prosody>" +
            "</voice></speak>"

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", CHROME_UA)
            .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
            .header("Pragma", "no-cache")
            .header("Cache-Control", "no-cache")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cookie", "muid=${randomHex()};")
            .build()

        return suspendCancellableCoroutine { cont ->
            var completed = false
            outFile.parentFile?.mkdirs()
            if (outFile.exists()) outFile.delete()

            fun finish(ws: WebSocket, error: Throwable?) {
                if (completed) return
                completed = true
                try { ws.close(1000, null) } catch (_: Exception) { }
                if (error != null) {
                    if (outFile.exists() && outFile.length() == 0L) outFile.delete()
                    if (cont.isActive) cont.resumeWithException(error)
                } else if (outFile.exists() && outFile.length() > 0L) {
                    if (cont.isActive) cont.resume(outFile)
                } else {
                    outFile.delete()
                    if (cont.isActive) {
                        cont.resumeWithException(IllegalStateException("Ses üretilemedi (boş yanıt)"))
                    }
                }
            }

            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(
                        "X-Timestamp:${dateToString()}\r\n" +
                            "Content-Type:application/json; charset=utf-8\r\n" +
                            "Path:speech.config\r\n\r\n" +
                            "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":" +
                            "{\"sentenceBoundaryEnabled\":\"true\",\"wordBoundaryEnabled\":\"false\"}," +
                            "\"outputFormat\":\"audio-24khz-48kbitrate-mono-mp3\"}}}}\r\n"
                    )
                    webSocket.send(
                        "X-RequestId:$requestId\r\n" +
                            "Content-Type:application/ssml+xml\r\n" +
                            "X-Timestamp:${dateToString()}Z\r\n" +
                            "Path:ssml\r\n\r\n$ssml"
                    )
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("Path:turn.end")) finish(webSocket, null)
                }

                override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                    if (bytes.size < 2) return
                    val arr = bytes.toByteArray()
                    val headerLen = ((arr[0].toInt() and 0xff) shl 8) or (arr[1].toInt() and 0xff)
                    if (headerLen + 2 > arr.size) return
                    val headers = String(arr, 0, headerLen, Charsets.ISO_8859_1)
                    if (!headers.contains("Path:audio")) return
                    if (!headers.contains("audio/mpeg")) return
                    val body = bytes.substring(headerLen + 2, bytes.size)
                    if (body.size == 0) return
                    try {
                        outFile.appendBytes(body.toByteArray())
                    } catch (e: Exception) {
                        finish(webSocket, e)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    finish(webSocket, t)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!completed) finish(webSocket, IllegalStateException("Bağlantı kapandı: $reason"))
                }
            }

            val ws = client.newWebSocket(request, listener)
            cont.invokeOnCancellation {
                try { ws.cancel() } catch (_: Exception) { }
            }
        }
    }

    private fun randomHex(): String = UUID.randomUUID().toString()
        .replace("-", "").take(32).uppercase(Locale.ROOT)

    /** Seçilen ses moduna ve metne göre ses adı. */
    fun voiceFor(voiceMode: String, text: String): String {
        if (arabicRatio(text) >= 0.15) {
            return if (voiceMode == "ar_male" || voiceMode == "male") VOICE_AR_MALE else VOICE_AR_FEMALE
        }
        return when (voiceMode) {
            "male" -> VOICE_TR_MALE
            "multi" -> VOICE_MULTI
            else -> VOICE_TR_FEMALE
        }
    }

    /** Arapça ağırlıklı satırları (ayet metinleri) atar; Türkçe meal satırları kalır. */
    fun filterArabicLines(text: String): String =
        text.lines().filter { it.isBlank() || arabicRatio(it) < 0.5 }.joinToString("\n")

    fun arabicRatio(text: String): Double {
        if (text.isEmpty()) return 0.0
        var arabic = 0
        var letters = 0
        for (ch in text) {
            if (ch.isLetter()) {
                letters++
                val c = ch.code
                if (c in 0x0600..0x06FF || c in 0x0750..0x077F || c in 0xFB50..0xFEFF) arabic++
            }
        }
        return if (letters == 0) 0.0 else arabic.toDouble() / letters
    }
}
