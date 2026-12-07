import kotlinx.serialization.Serializable

/** One identified subject: the knowledge card the app shows, quizzes and saves. */
@Serializable
data class Discovery(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val keyFacts: List<String> = emptyList(),
    val howItWorks: String = "",
    val history: String = "",
    val funFacts: List<String> = emptyList(),
    /** The single most surprising fact about the subject. */
    val wowFact: String = "",
    /** Tappable regions on the photo, with x/y as 0-100 percentages. */
    val hotspots: List<Hotspot> = emptyList(),
    /** Facts pulled live from the web (context.dev), with their source URLs. */
    val webFacts: List<String> = emptyList(),
    val webSources: List<String> = emptyList(),
    /** File name of the saved photo inside the app storage dir, if any. */
    val imageFileName: String? = null,
    val createdAtEpochMs: Long = 0L,
)

/** One tappable region on a photo: a visible part worth learning about. */
@Serializable
data class Hotspot(
    val label: String,
    /** Horizontal position in the photo, 0-100 (% of width). */
    val x: Float = 50f,
    /** Vertical position in the photo, 0-100 (% of height). */
    val y: Float = 50f,
    /** One sentence about this part of the photo. */
    val detail: String = "",
)

/** One multiple-choice quiz question generated from a knowledge card. */
@Serializable
data class QuizQuestion(
    val question: String,
    val options: List<String>,
    val answerIndex: Int,
    val explanation: String = "",
)

/** On-device settings: the two API keys plus the quiz streak/stats. */
@Serializable
data class AppSettings(
    val subqKey: String = "",
    val contextKey: String = "",
    val quizzesCompleted: Int = 0,
    val bestScore: Int = 0,
    val quizStreakDays: Int = 0,
    /** Epoch day (UTC) of the last completed quiz; 0 = never. */
    val lastQuizEpochDay: Long = 0L,
)

fun newDiscoveryId(nowMs: Long): String = "d${nowMs}_${(0..8999).random() + 1000}"
