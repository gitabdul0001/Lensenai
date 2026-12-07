import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Network layer for Lensenai.
 *
 * Two providers, both keyed by the user's own API keys from Settings
 * (never in code or in the repo):
 *
 *  - SubQ Savant (https://api.subq.ai/v1/chat/completions): OpenAI-compatible
 *    chat completions with vision. Request is one user message whose content
 *    is an array of typed parts: a text part plus an image_url part carrying
 *    the photo as a data URL. We read only choices[0].message.content.
 *  - context.dev (https://api.context.dev/v1/web/search and /v1/web/scrape):
 *    live web facts. The search body is exactly {"query": "..."} — unknown
 *    fields are rejected with 400.
 *
 * All calls are best-effort: a failed web lookup never fails a card, it
 * just leaves the live-fact slot empty.
 */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
class LensenaiApi {
    private val apiJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private val client = HttpClient(CIO) {
        install(ContentNegotiation) { json(apiJson) }
        install(HttpTimeout) { requestTimeoutMillis = 60_000 }
    }

    // ------------------------------------------------------------------ SubQ

    private fun subqRequest(prompt: String, imageBase64: String?, maxTokens: Int): SubqRequest {
        val parts = mutableListOf(ContentPart(type = "text", text = prompt))
        if (imageBase64 != null) {
            parts += ContentPart(
                type = "image_url",
                image_url = ImageUrl(url = "data:image/jpeg;base64,$imageBase64"),
            )
        }
        return SubqRequest(
            model = SUBQ_MODEL,
            messages = listOf(ChatMessage(role = "user", content = parts)),
            max_tokens = maxTokens,
        )
    }

    private suspend fun subqChat(
        apiKey: String,
        prompt: String,
        imageBase64: String?,
        maxTokens: Int,
    ): String? {
        return try {
            val response: SubqResponse = client.post(SUBQ_URL) {
                header("Authorization", "Bearer $apiKey")
                contentType(ContentType.Application.Json)
                setBody(subqRequest(prompt, imageBase64, maxTokens))
            }.body()
            response.choices.firstOrNull()?.message?.content?.trim()?.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Identify the subject in [imageBase64] (JPEG, base64). Returns the
     * parsed JSON from the model, or null when the call or the parse fails.
     */
    suspend fun identify(imageBase64: String, apiKey: String): IdentificationJson? {
        val prompt = """
            Look at this photo and identify the main subject. Reply with STRICT JSON
            only — no markdown fences, no extra text — with exactly these fields:
            {
              "name": "short name of the subject",
              "category": "one of: plant, animal, food, machine, place, object, art, science, other",
              "description": "2-3 sentences explaining what it is",
              "keyFacts": ["fact 1", "fact 2", "fact 3"],
              "howItWorks": "1-2 sentences on how it works, or null if not applicable",
              "history": "1-2 sentences of history or background",
              "funFacts": ["fun fact 1", "fun fact 2"],
              "wowFact": "the single most surprising fact about it, one sentence",
              "hotspots": [
                {"label": "short name of a visible part", "x": 50, "y": 50, "detail": "one sentence about this part of the photo"}
              ]
            }
            The "hotspots" array must have 3-5 entries for clearly visible parts of
            the subject in this photo. x and y are percentages (0-100) of the photo's
            width and height, pointing at the centre of that part. Keep every string
            short and plain.
        """.trimIndent()
        val raw = subqChat(apiKey, prompt, imageBase64, maxTokens = 1600) ?: return null
        return try {
            apiJson.decodeFromString(IdentificationJson.serializer(), extractJsonObject(raw))
        } catch (e: Exception) {
            null
        }
    }

    /** Generate exactly 5 multiple-choice quiz questions from a card. */
    suspend fun generateQuiz(discovery: Discovery, apiKey: String): List<QuizQuestion> {
        val prompt = """
            You are writing a fun quiz about this subject: ${discovery.name}.
            Facts to base the questions on: ${discovery.keyFacts.joinToString("; ")}.
            ${discovery.description}
            Reply with STRICT JSON only — no markdown fences, no extra text — an
            object with a "questions" array of exactly 5 objects, each with:
            {"question": "...", "options": ["a", "b", "c", "d"], "answerIndex": 0,
             "explanation": "one short sentence"}
            Exactly one option per question is correct. Vary which position the
            correct answer is in.
        """.trimIndent()
        val raw = subqChat(apiKey, prompt, imageBase64 = null, maxTokens = 2000) ?: return emptyList()
        return try {
            apiJson.decodeFromString(
                QuizQuestionList.serializer(),
                extractJsonArray(raw),
            ).questions
        } catch (e: Exception) {
            emptyList()
        }
    }

    // ------------------------------------------------------------- context.dev

    /** Live web facts about [subject]. Never throws; empty on any failure. */
    suspend fun enrichWeb(subject: String, apiKey: String): Pair<List<String>, List<String>> {
        return try {
            val response: ContextSearchResponse = client.post(CONTEXT_SEARCH_URL) {
                header("Authorization", "Bearer $apiKey")
                contentType(ContentType.Application.Json)
                setBody(ContextSearchRequest(query = subject))
            }.body()
            val facts = response.results
                .mapNotNull { it.description?.takeIf { d -> d.isNotBlank() } }
                .take(4)
            val sources = response.results.mapNotNull { it.url }.take(3)
            facts to sources
        } catch (e: Exception) {
            emptyList<String>() to emptyList<String>()
        }
    }

    /**
     * A live fact about one hotspot of a photo: searches the web for the
     * subject plus the hotspot label, scrapes the top result, and returns
     * the first useful sentences plus the source URL. Falls back to the
     * search result's description when scraping fails. Null when nothing
     * useful comes back.
     */
    suspend fun hotspotFact(subject: String, label: String, apiKey: String): Pair<String, String?>? {
        val search: ContextSearchResponse = try {
            client.post(CONTEXT_SEARCH_URL) {
                header("Authorization", "Bearer $apiKey")
                contentType(ContentType.Application.Json)
                setBody(ContextSearchRequest(query = "$subject $label"))
            }.body()
        } catch (e: Exception) {
            return null
        }
        val top = search.results.firstOrNull() ?: return null
        val url = top.url
        if (url != null) {
            val scraped = scrape(url, apiKey)
            val fact = scraped?.let { extractFact(it) }
            if (fact != null) return fact to url
        }
        val description = top.description?.takeIf { it.isNotBlank() } ?: return null
        return description to url
    }

    /** Scrape a page to markdown and return the raw text, or null. */
    suspend fun scrape(url: String, apiKey: String): String? {
        return try {
            val response: ScrapeResponse = client.post(CONTEXT_SCRAPE_URL) {
                header("Authorization", "Bearer $apiKey")
                contentType(ContentType.Application.Json)
                setBody(ScrapeRequest(url = url))
            }.body()
            response.markdown
                ?: response.content
                ?: response.text
                ?: response.result?.markdown
                ?: response.result?.content
                ?: response.data?.markdown
                ?: response.data?.content
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Pull the first {...} block out of a chat reply (tolerates fences). */
    private fun extractJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
    }

    /** Pull the first [...] block out of a chat reply (tolerates fences). */
    private fun extractJsonArray(raw: String): String {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
    }

    /**
     * Turn scraped markdown into one short fact: strip markdown noise and
     * keep the first sentences, up to ~300 characters.
     */
    private fun extractFact(markdown: String): String? {
        val clean = markdown
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("!\\[[^]]*\\]\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^]]*\\]\\([^)]*\\)"), " ")
            .replace(Regex("[#*_`>|\\[\\]()]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.length < 40) return null
        val sentences = clean.split(Regex("(?<=\\.)\\s+"))
            .filter { it.length > 20 }
        val out = StringBuilder()
        for (sentence in sentences) {
            if (out.length + sentence.length > 300 && out.isNotEmpty()) break
            if (out.isNotEmpty()) out.append(' ')
            out.append(sentence.trim())
        }
        val fact = out.toString().trim()
        return fact.takeIf { it.length >= 40 }
    }

    companion object {
        const val SUBQ_URL = "https://api.subq.ai/v1/chat/completions"
        const val SUBQ_MODEL = "subq-savant-1.4"
        const val CONTEXT_SEARCH_URL = "https://api.context.dev/v1/web/search"
        const val CONTEXT_SCRAPE_URL = "https://api.context.dev/v1/web/scrape"
    }
}

// ------------------------------------------------------------------- requests

@Serializable
data class ImageUrl(val url: String)

@Serializable
data class ContentPart(
    val type: String,
    val text: String? = null,
    val image_url: ImageUrl? = null,
)

@Serializable
data class ChatMessage(val role: String, val content: List<ContentPart>)

@Serializable
data class SubqRequest(val model: String, val messages: List<ChatMessage>, val max_tokens: Int)

@Serializable
data class ContextSearchRequest(val query: String)

@Serializable
data class ScrapeFormats(val markdown: Boolean = true)

@Serializable
data class ScrapeSharedParams(val mainContentOnly: Boolean = true)

@Serializable
data class ScrapeRequest(
    val url: String,
    val formats: ScrapeFormats = ScrapeFormats(),
    val sharedParams: ScrapeSharedParams = ScrapeSharedParams(),
)

// ------------------------------------------------------------------ responses

@Serializable
data class SubqResponseMessage(val role: String? = null, val content: String? = null)

@Serializable
data class SubqChoice(val message: SubqResponseMessage? = null)

@Serializable
data class SubqResponse(val choices: List<SubqChoice> = emptyList())

@Serializable
data class ContextResult(
    val url: String? = null,
    val title: String? = null,
    val description: String? = null,
)

@Serializable
data class ContextSearchResponse(val results: List<ContextResult> = emptyList())

@Serializable
data class ScrapeData(val markdown: String? = null, val content: String? = null)

@Serializable
data class ScrapeResponse(
    val markdown: String? = null,
    val content: String? = null,
    val text: String? = null,
    val result: ScrapeData? = null,
    val data: ScrapeData? = null,
)

// ------------------------------------------------------- model-shaped payloads

/** The strict JSON the vision model returns for a photo. */
@Serializable
data class IdentificationJson(
    val name: String = "",
    val category: String = "other",
    val description: String = "",
    val keyFacts: List<String> = emptyList(),
    val howItWorks: String? = null,
    val history: String? = null,
    val funFacts: List<String> = emptyList(),
    val wowFact: String = "",
    val hotspots: List<Hotspot> = emptyList(),
)

@Serializable
data class QuizQuestionList(val questions: List<QuizQuestion>)
