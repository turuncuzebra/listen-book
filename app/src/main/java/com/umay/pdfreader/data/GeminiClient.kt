package com.umay.pdfreader.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Kullanıcının Gemini API anahtarıyla sayfa/kitap özeti üretir. */
object GeminiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    /** [prompt] boş olamaz. Hata durumunda exception fırlatır. */
    @Throws(Exception::class)
    fun ask(apiKey: String, prompt: String): String {
        val key = apiKey.trim()
        if (key.isBlank()) throw IllegalStateException("Gemini API anahtarı boş")
        val body = JSONObject()
            .put("contents", org.json.JSONArray().put(
                JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", prompt)))
            ))
            .toString()
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
            .header("x-goog-api-key", key)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gemini hatası (${resp.code}): " + text.take(200))
            }
            val o = JSONObject(text)
            val parts = o.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            val sb = StringBuilder()
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    sb.append(parts.optJSONObject(i)?.optString("text", "") ?: "")
                }
            }
            val out = sb.toString().trim()
            if (out.isEmpty()) throw IllegalStateException("Gemini boş yanıt döndürdü")
            return out
        }
    }

    fun pageSummaryPrompt(title: String, page: Int, text: String): String =
        "Aşağıda \"$title\" adlı kitabın ${page + 1}. sayfasının metni var. " +
            "Bu sayfayı Türkçe, 5-8 maddelik kısa ve anlaşılır bir özetle çıkar. " +
            "Önemli terimleri koru, gereksiz tekrar yapma.\n\n---\n" + text.take(16000)

    fun bookSummaryPrompt(title: String, text: String): String =
        "Aşağıda \"$title\" adlı kitabın ilk bölümlerinden alınan metin var. " +
            "Kitabın konusunu, ana fikirlerini ve bölüm akışını Türkçe, kısa maddeler halinde özetle. " +
            "Sonunda 3 soruluk bir \"neler öğrendim\" listesi ekle.\n\n---\n" + text.take(28000)
}
