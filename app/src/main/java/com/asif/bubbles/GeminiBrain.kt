package com.asif.bubbles

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object GeminiBrain {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    private val MODELS = listOf("gemini-flash-latest", "gemini-flash-latest", "gemini-flash-lite-latest")
    private val client = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()

    data class Reply(val text: String, val tool: String?, val args: JSONObject)

    /** A trailing ? marks an optional parameter. */
    private fun tool(name: String, about: String, vararg params: String): JSONObject {
        val props = JSONObject()
        params.forEach { props.put(it.removeSuffix("?"), JSONObject().put("type", "STRING")) }
        val schema = JSONObject().put("type", "OBJECT").put("properties", props)
            .put("required", JSONArray(params.filterNot { it.endsWith("?") }))
        return JSONObject().put("name", name).put("description", about).put("parameters", schema)
    }

    private val tools = JSONArray()
        .put(tool("insert_code_at_cursor", "Type code at the cursor", "code"))
        .put(tool("open_app", "Open an installed app", "name"))
        .put(tool("manage_file", "File in shared storage. action: read, write or delete", "action", "path", "content?"))
        .put(tool("send_message", "Draft a message. recipient: phone number or name", "recipient", "body"))
        .put(tool("run_termux_script", "Run a bash script file in Termux. args: space separated", "path", "args?"))
        .put(tool("system_action", "type: lock, recents, home or back", "type"))

    suspend fun ask(
        key: String, prompt: String, image: String? = null, history: List<Pair<String, String>> = emptyList()
    ): Reply = withContext(Dispatchers.IO) {
        fun parts(text: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))
        val contents = JSONArray()
        history.forEach { (user, model) ->
            contents.put(parts(user).put("role", "user")).put(parts(model).put("role", "model"))
        }
        val turn = parts(prompt).put("role", "user")
        if (image != null) turn.getJSONArray("parts").put(
            JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", image))
        )
        contents.put(turn)
        val body = JSONObject()
            .put("systemInstruction", parts("You are Bubbles, a phone assistant. Reply briefly. Call at most one tool."))
            .put("contents", contents)
        // No tools with screenshots: text on screen must not be able to trigger actions
        if (image == null) body.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", tools)))
        val payload = body.toString()
        fun call(model: String) = client.newCall(
            Request.Builder().url(BASE + model + ":generateContent").header("x-goog-api-key", key)
                .post(payload.toRequestBody("application/json".toMediaType())).build()
        ).execute()
        var result = call(MODELS[0])
        for (model in MODELS.drop(1)) {
            if (result.code !in listOf(429, 500, 503)) break
            result.close()
            delay(2000)
            result = call(model)
        }
        result.use { response ->
            val raw = response.body?.string().orEmpty()
            check(response.isSuccessful) { "Gemini error ${response.code}" }
            val out = JSONObject(raw).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            var text = ""
            for (i in 0 until out.length()) {
                val part = out.getJSONObject(i)
                part.optJSONObject("functionCall")?.let {
                    return@use Reply(text, it.getString("name"), it.optJSONObject("args") ?: JSONObject())
                }
                if (!part.optBoolean("thought")) text += part.optString("text")
            }
            Reply(text, null, JSONObject())
        }
    }
}
