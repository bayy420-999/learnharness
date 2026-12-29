package app.learnharness.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/** Minimal local-API client: HttpURLConnection + org.json, no extra deps. */
object Api {
    private fun base() = "http://127.0.0.1:${ServerState.port}"

    private fun conn(path: String, method: String): HttpURLConnection =
        (URL(base() + path).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 0
            setRequestProperty("X-LH-Android-Token", ServerState.token)
            setRequestProperty("x-learnharness-desktop", ServerState.token)
            setRequestProperty("Origin", base())
            setRequestProperty("Sec-Fetch-Site", "same-origin")
            setRequestProperty("Accept", "application/json")
        }

    fun get(path: String, headers: Map<String, String> = emptyMap()): JSONObject {
        val c = conn(path, "GET")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (c.responseCode !in 200..299) {
            val err = c.errorStream?.bufferedReader()?.readText()?.take(300)
            AppLog.log("GET $path HTTP ${c.responseCode} $err")
            throw java.io.IOException("HTTP ${c.responseCode} $path $err")
        }
        return JSONObject(c.inputStream.bufferedReader().readText())
    }

    fun getEtag(path: String): Pair<JSONObject, String?> {
        val c = conn(path, "GET")
        if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode} $path")
        return JSONObject(c.inputStream.bufferedReader().readText()) to c.getHeaderField("etag")
    }

    fun send(path: String, method: String, body: JSONObject,
             headers: Map<String, String> = emptyMap()): Pair<Int, JSONObject> {
        val c = conn(path, method)
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader()?.readText() ?: "{}"
        return c.responseCode to runCatching { JSONObject(text) }.getOrElse { JSONObject() }
    }

    /**
     * POST /api/chat and consume SSE. onEvent gets each parsed event object;
     * returns HTTP status. 409 = a turn is already running (caller retries).
     */
    fun streamChat(chatId: String, text: String, onEvent: (JSONObject) -> Unit): Int =
        streamInput(chatId, JSONObject().put("type", "text").put("text", text), onEvent)

    /** OG answer event: POST /api/chat {input:{type:"answer",toolCallId,answer}}. */
    fun streamAnswer(chatId: String, toolCallId: String, answer: JSONObject,
                     onEvent: (JSONObject) -> Unit): Int =
        streamInput(chatId, JSONObject().put("type", "answer")
            .put("toolCallId", toolCallId).put("answer", answer), onEvent)

    fun streamInput(chatId: String, input: JSONObject, onEvent: (JSONObject) -> Unit): Int {
        val c = conn("/api/chat", "POST")
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        val body = JSONObject().put("chatId", chatId).put("input", input)
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode != 200) {
            AppLog.log("streamChat HTTP ${c.responseCode}")
            runCatching { c.errorStream?.bufferedReader()?.readText() }
            return c.responseCode
        }
        BufferedReader(InputStreamReader(c.inputStream)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val l = line!!.trim()
                if (!l.startsWith("data:")) continue
                val payload = l.removePrefix("data:").trim()
                if (payload == "[DONE]") break
                runCatching { onEvent(JSONObject(payload)) }
                    .onFailure { AppLog.log("sse parse fail: ${it.message}") }
            }
        }
        return 200
    }
}

data class Session(
    val id: String, val title: String, val kind: String,
    val updatedAt: String, val busy: Boolean, val pendingQuestion: Boolean,
    val modelId: String?, val phase: String = "", val messageCount: Int = 0,
)

data class ToolCard(val name: String, val args: String, val id: String = "",
    val imageData: String = "", val imageMime: String = "image/png")

data class QuestionCard(val prompt: String, val options: List<String>,
    val correct: Int, val explanation: String, val toolCallId: String = "",
    val kind: String = "quiz", val tool: String = "")

data class Msg(
    val role: String, // user | assistant | tool | system
    val text: String,
    val thinking: String = "",
    val tools: List<ToolCard> = emptyList(),
    val question: QuestionCard? = null,
)

fun parseSessions(root: JSONObject): List<Session> {
    val arr = root.optJSONArray("chats") ?: JSONArray()
    return (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        Session(
            id = o.optString("id"),
            title = o.optString("title", "Untitled"),
            kind = o.optString("kind", "teach"),
            updatedAt = o.optString("updatedAt"),
            busy = o.optBoolean("busy"),
            pendingQuestion = o.optBoolean("pendingQuestion"),
            modelId = o.optJSONObject("settings")?.optJSONObject("model")?.optString("id"),
            phase = o.optString("phase"), messageCount = o.optInt("messageCount"),
        )
    }.sortedByDescending { it.updatedAt }
}

/** Native agent message -> display Msg. Null = marker we don't render. */
fun parseMessage(o: JSONObject): Msg? {
    val role = o.optString("role")
    val content = o.opt("content")
    val texts = StringBuilder()
    val thinking = StringBuilder()
    val tools = mutableListOf<ToolCard>()
    var question: QuestionCard? = null
    when (content) {
        is String -> texts.append(content)
        is JSONArray -> for (i in 0 until content.length()) {
            val p = content.optJSONObject(i) ?: continue
            when (p.optString("type")) {
                "text" -> texts.append(p.optString("text"))
                "thinking" -> thinking.append(p.optString("thinking"))
                "image" -> tools.add(ToolCard("figure", "", imageData = p.optString("data"),
                    imageMime = p.optString("mimeType", "image/png")))
                "toolCall" -> {
                    val name = p.optString("name", "tool")
                    val args = p.optJSONObject("arguments") ?: JSONObject()
                    if (name in QUESTION_TOOLS) {
                        question = parseQuestion(name, p.optString("id"), args) ?: question
                    } else tools.add(ToolCard(name, args.toString(), p.optString("id")))
                }
            }
        }
    }
    return when (role) {
        "user" -> if (texts.isBlank() && tools.isEmpty()) null
            else Msg("user", texts.toString(), tools = tools)
        "assistant" ->
            if (texts.isBlank() && tools.isEmpty() && thinking.isBlank() && question == null) null
            else Msg("assistant", texts.toString(), thinking.toString(), tools, question)
        "toolResult" -> {
            val name = o.optString("toolName", "tool")
            if (texts.isBlank() && tools.isEmpty()) null
            else Msg("assistant", "", tools = listOf(
                ToolCard(name, JSONObject().put("result", texts.toString()).toString(),
                    o.optString("toolCallId"))) + tools)
        }
        "custom" -> if (texts.isBlank()) null else Msg("assistant", texts.toString())
        else -> null
    }
}

private val QUESTION_TOOLS = setOf("quiz", "probe", "ask_user_question", "explain", "recall")

private fun parseQuestion(tool: String, id: String, a: JSONObject): QuestionCard? {
    val prompt = listOf("question", "prompt", "text", "questionText")
        .firstNotNullOfOrNull { a.optString(it).takeIf { v -> v.isNotBlank() } } ?: return null
    val opts = mutableListOf<String>()
    val arr = a.optJSONArray("options") ?: a.optJSONArray("choices")
    if (arr != null) for (i in 0 until arr.length()) {
        val v = arr.opt(i)
        opts.add(when (v) {
            is JSONObject -> v.optString("label", v.optString("text", v.toString()))
            else -> v.toString()
        })
    }
    val kind = when (tool) { "quiz", "probe" -> "quiz"; "explain", "recall" -> "explain"; else -> "ask" }
    return QuestionCard(prompt, opts, a.optInt("correctIndex", -1),
        a.optString("explanation"), id, kind, tool)
}

fun parseHistory(root: JSONObject): List<Msg> {
    val arr = root.optJSONArray("messages") ?: JSONArray()
    return (0 until arr.length()).mapNotNull { parseMessage(arr.getJSONObject(it)) }
}
