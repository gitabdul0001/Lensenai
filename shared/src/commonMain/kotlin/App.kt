import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Card
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Scaffold
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.TextField
import androidx.compose.material.TopAppBar
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LensenaiColors = lightColors(
    primary = Color(0xFF0E7490),
    primaryVariant = Color(0xFF155E75),
    secondary = Color(0xFFD97706),
    background = Color(0xFFF8FAFC),
    surface = Color.White,
    onPrimary = Color.White,
    onSecondary = Color.White,
)

private val CorrectGreen = Color(0xFF15803D)
private val WrongRed = Color(0xFFB91C1C)
private val ErrorRed = Color(0xFFB91C1C)

/** dd/mm/yyyy from epoch millis, computed without platform date APIs. */
fun formatDate(epochMs: Long): String {
    val days = (epochMs / 86_400_000L).toInt()
    val z = days + 719468
    val era = (if (z >= 0) z else z - 146096) / 146097
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val y = yoe + era * 400
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val year = if (m <= 2) y + 1 else y
    return "${d.toString().padStart(2, '0')}/${m.toString().padStart(2, '0')}/$year"
}

sealed interface Screen {
    object Discover : Screen
    data class Card(val discovery: Discovery) : Screen
    data class Quiz(val discovery: Discovery) : Screen
    object History : Screen
    object Settings : Screen
}

/** Holds all UI state and talks to the APIs + on-device store. */
class LensenaiController(
    val photoPicker: PhotoPicker,
    private val scope: CoroutineScope,
) {
    var settings by mutableStateOf(DiscoveryStore.loadSettings())
        private set
    var history by mutableStateOf(DiscoveryStore.loadHistory())
        private set
    var screen by mutableStateOf<Screen>(Screen.Discover)
        private set

    var photoBytes by mutableStateOf<ByteArray?>(null)
        private set
    var photoBitmap by mutableStateOf<ImageBitmap?>(null)
        private set

    var busy by mutableStateOf(false)
        private set
    var busyMessage by mutableStateOf("")
        private set
    var error by mutableStateOf<String?>(null)
        private set

    var quizQuestions by mutableStateOf<List<QuizQuestion>>(emptyList())
        private set
    var quizIndex by mutableStateOf(0)
        private set
    var quizSelected by mutableStateOf<Int?>(null)
        private set
    var quizScore by mutableStateOf(0)
        private set
    var quizFinished by mutableStateOf(false)
        private set

    /** Hotspot the user tapped on the photo, and its live fact from the web. */
    var selectedHotspot by mutableStateOf<Hotspot?>(null)
        private set
    var hotspotFact by mutableStateOf<String?>(null)
        private set
    var hotspotFactSource by mutableStateOf<String?>(null)
        private set
    var hotspotFactLoading by mutableStateOf(false)
        private set
    var hotspotFactNote by mutableStateOf<String?>(null)
        private set
    private val hotspotFactCache = mutableMapOf<String, Pair<String, String?>>()

    /** Short "copied to clipboard" note shown after sharing. */
    var shareNote by mutableStateOf<String?>(null)
        private set

    private val api = LensenaiApi()

    fun go(target: Screen) {
        error = null
        screen = target
    }

    fun newPhoto() {
        photoBytes = null
        photoBitmap = null
        error = null
        shareNote = null
        clearHotspot()
        screen = Screen.Discover
    }

    private fun clearHotspot() {
        selectedHotspot = null
        hotspotFact = null
        hotspotFactSource = null
        hotspotFactLoading = false
        hotspotFactNote = null
    }

    fun pickPhoto(fromCamera: Boolean) {
        scope.launch {
            error = null
            val bytes = try {
                if (fromCamera) photoPicker.takePhoto() else photoPicker.pickFromGallery()
            } catch (e: Exception) {
                error = "Could not get the photo (${e.message ?: "unknown error"})."
                null
            }
            if (bytes != null && bytes.isNotEmpty()) {
                photoBytes = bytes
                photoBitmap = withContext(Dispatchers.Default) { decodeImageBitmap(bytes) }
            }
        }
    }

    fun identify() {
        val bytes = photoBytes ?: return
        val key = settings.subqKey.trim()
        if (key.isEmpty()) {
            error = "Add your SubQ API key in Settings first — identification needs it."
            screen = Screen.Settings
            return
        }
        scope.launch {
            busy = true
            error = null
            try {
                busyMessage = "Identifying with SubQ Savant…"
                val upload = withContext(Dispatchers.Default) { prepareImageForUpload(bytes) }
                val identified = api.identify(encodeBase64(upload), key)
                if (identified == null) {
                    error = "Could not identify this photo. Check your SubQ key and try again."
                    return@launch
                }
                var webFacts: List<String> = emptyList()
                var webSources: List<String> = emptyList()
                if (settings.contextKey.isNotBlank()) {
                    busyMessage = "Looking up live facts on the web…"
                    val enriched = api.enrichWeb(identified.name, settings.contextKey.trim())
                    webFacts = enriched.first
                    webSources = enriched.second
                }
                val now = currentTimeMs()
                val id = newDiscoveryId(now)
                val fileName = DiscoveryStore.savePhoto(id, bytes)
                val discovery = Discovery(
                    id = id,
                    name = identified.name.ifBlank { "Unknown subject" },
                    category = identified.category.ifBlank { "Unknown" },
                    description = identified.description,
                    keyFacts = identified.keyFacts,
                    howItWorks = identified.howItWorks.orEmpty(),
                    history = identified.history.orEmpty(),
                    funFacts = identified.funFacts,
                    wowFact = identified.wowFact,
                    hotspots = identified.hotspots,
                    webFacts = webFacts,
                    webSources = webSources,
                    imageFileName = fileName,
                    createdAtEpochMs = now,
                )
                history = listOf(discovery) + history
                DiscoveryStore.saveHistory(history)
                photoBitmap = decodeImageBitmap(bytes)
                clearHotspot()
                screen = Screen.Card(discovery)
            } catch (e: Exception) {
                error = "Something went wrong (${e.message ?: "unknown error"}). Try again."
            } finally {
                busy = false
                busyMessage = ""
            }
        }
    }

    fun openDiscovery(discovery: Discovery) {
        scope.launch {
            photoBytes = discovery.imageFileName?.let { DiscoveryStore.loadPhotoBytes(it) }
            photoBitmap = photoBytes?.let { withContext(Dispatchers.Default) { decodeImageBitmap(it) } }
            clearHotspot()
            screen = Screen.Card(discovery)
        }
    }

    /** Tap a hotspot on the photo: show its detail and fetch a live web fact. */
    fun selectHotspot(hotspot: Hotspot?, discovery: Discovery) {
        selectedHotspot = hotspot
        hotspotFact = null
        hotspotFactSource = null
        hotspotFactNote = null
        if (hotspot == null) return
        val cached = hotspotFactCache[hotspot.label]
        if (cached != null) {
            hotspotFact = cached.first
            hotspotFactSource = cached.second
            return
        }
        val key = settings.contextKey.trim()
        if (key.isEmpty()) {
            hotspotFactNote = "Add a context.dev key in Settings for a live fact about this spot."
            return
        }
        scope.launch {
            hotspotFactLoading = true
            try {
                val result = api.hotspotFact(discovery.name, hotspot.label, key)
                if (result != null) {
                    hotspotFact = result.first
                    hotspotFactSource = result.second
                    hotspotFactCache[hotspot.label] = result
                } else {
                    hotspotFactNote = "No live fact found for this spot."
                }
            } catch (e: Exception) {
                hotspotFactNote = "Could not load a live fact."
            } finally {
                hotspotFactLoading = false
            }
        }
    }

    /** Copy a shareable summary of a card to the clipboard. */
    fun shareDiscovery(discovery: Discovery) {
        val text = buildString {
            append("I learned about ${discovery.name} with Lensenai!\n")
            append(discovery.description)
            if (discovery.wowFact.isNotBlank()) append("\nWow: ${discovery.wowFact}")
            if (discovery.keyFacts.isNotEmpty()) {
                append("\nKey facts:")
                discovery.keyFacts.forEach { append("\n- $it") }
            }
        }
        copyToClipboard(text)
        shareNote = "Copied — paste it anywhere to share."
    }

    /** Copy the quiz result to the clipboard. */
    fun shareQuizResult(discovery: Discovery) {
        copyToClipboard(
            "I scored $quizScore/${quizQuestions.size} on the ${discovery.name} quiz " +
                "with Lensenai! My streak is ${settings.quizStreakDays} day(s).",
        )
        shareNote = "Result copied — paste it anywhere to share."
    }

    fun deleteDiscovery(discovery: Discovery) {
        discovery.imageFileName?.let { DiscoveryStore.deletePhoto(it) }
        history = history.filter { it.id != discovery.id }
        DiscoveryStore.saveHistory(history)
        if (screen is Screen.Card && (screen as Screen.Card).discovery.id == discovery.id) {
            screen = Screen.History
        }
    }

    fun startQuiz(discovery: Discovery) {
        val key = settings.subqKey.trim()
        if (key.isEmpty()) {
            error = "Add your SubQ API key in Settings first — quiz questions need it."
            screen = Screen.Settings
            return
        }
        scope.launch {
            busy = true
            busyMessage = "Writing 5 questions…"
            error = null
            try {
                quizQuestions = api.generateQuiz(discovery, key)
                if (quizQuestions.isEmpty()) {
                    error = "Could not build the quiz. Check your SubQ key and try again."
                    return@launch
                }
                quizIndex = 0
                quizSelected = null
                quizScore = 0
                quizFinished = false
                screen = Screen.Quiz(discovery)
            } catch (e: Exception) {
                error = "Could not build the quiz (${e.message ?: "unknown error"})."
            } finally {
                busy = false
                busyMessage = ""
            }
        }
    }

    fun answerQuiz(optionIndex: Int) {
        if (quizSelected != null) return
        quizSelected = optionIndex
        val current = quizQuestions.getOrNull(quizIndex) ?: return
        if (optionIndex == current.answerIndex) quizScore += 1
    }

    fun nextQuizQuestion() {
        if (quizIndex + 1 >= quizQuestions.size) {
            finishQuiz()
        } else {
            quizIndex += 1
            quizSelected = null
        }
    }

    private fun finishQuiz() {
        quizFinished = true
        val today = epochDayOf(currentTimeMs())
        val streak = when {
            settings.lastQuizEpochDay == today -> settings.quizStreakDays
            settings.lastQuizEpochDay == today - 1 -> settings.quizStreakDays + 1
            settings.lastQuizEpochDay == 0L -> 1
            else -> 1
        }
        settings = settings.copy(
            quizzesCompleted = settings.quizzesCompleted + 1,
            bestScore = if (quizScore > settings.bestScore) quizScore else settings.bestScore,
            quizStreakDays = streak,
            lastQuizEpochDay = today,
        )
        DiscoveryStore.saveSettings(settings)
    }

    fun saveSettings(subqKey: String, contextKey: String) {
        settings = settings.copy(subqKey = subqKey.trim(), contextKey = contextKey.trim())
        DiscoveryStore.saveSettings(settings)
    }

    fun clearKeys() {
        settings = settings.copy(subqKey = "", contextKey = "")
        DiscoveryStore.saveSettings(settings)
    }
}

/** Current time in millis. Implemented per platform (expect/actual lives in store files). */
expect fun currentTimeMs(): Long

@Composable
fun App(photoPicker: PhotoPicker) {
    val scope = rememberCoroutineScope()
    val controller = remember(photoPicker) { LensenaiController(photoPicker, scope) }
    MaterialTheme(colors = LensenaiColors) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Lensenai", fontWeight = FontWeight.Bold) },
                    backgroundColor = MaterialTheme.colors.primary,
                    contentColor = Color.White,
                )
            },
            bottomBar = {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colors.surface),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    TextButton(onClick = { controller.go(Screen.Discover) }) { Text("Discover") }
                    TextButton(onClick = { controller.go(Screen.History) }) { Text("History (${controller.history.size})") }
                    TextButton(onClick = { controller.go(Screen.Settings) }) { Text("Settings") }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 640.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                ) {
                    when (val s = controller.screen) {
                        is Screen.Discover -> DiscoverScreen(controller)
                        is Screen.Card -> CardScreen(controller, s.discovery)
                        is Screen.Quiz -> QuizScreen(controller, s.discovery)
                        is Screen.History -> HistoryScreen(controller)
                        is Screen.Settings -> SettingsScreen(controller)
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun ErrorText(error: String?) {
    if (error != null) {
        Text(error, color = ErrorRed, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun BusyRow(busy: Boolean, message: String) {
    if (busy) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            CircularProgressIndicator()
            Text(message, modifier = Modifier.padding(start = 12.dp), fontSize = 14.sp)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
}

@Composable
private fun BulletList(items: List<String>) {
    Column {
        for (item in items) {
            Text("•  $item", fontSize = 15.sp, modifier = Modifier.padding(bottom = 6.dp))
        }
    }
}

@Composable
private fun DiscoverScreen(controller: LensenaiController) {
    Text("Point, shoot, learn.", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text(
        "Photograph anything — a plant, a machine, a monument — and Lensenai identifies it, " +
            "looks up live facts from the web, and quizzes you on it.",
        fontSize = 15.sp,
        modifier = Modifier.padding(top = 6.dp),
    )

    Spacer(Modifier.height(16.dp))
    val bitmap = controller.photoBitmap
    if (bitmap != null) {
        Image(
            bitmap, contentDescription = "Your photo",
            modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp),
            contentScale = ContentScale.FillWidth,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { controller.identify() },
            enabled = !controller.busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Identify this") }
        OutlinedButton(
            onClick = { controller.pickPhoto(fromCamera = false) },
            enabled = !controller.busy,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text("Choose a different photo") }
        if (controller.photoPicker.supportsCamera) {
            OutlinedButton(
                onClick = { controller.pickPhoto(fromCamera = true) },
                enabled = !controller.busy,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) { Text("Retake with camera") }
        }
    } else {
        Box(
            Modifier.fillMaxWidth().height(200.dp)
                .border(1.dp, MaterialTheme.colors.primary, MaterialTheme.shapes.medium)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("No photo yet", fontSize = 16.sp, color = MaterialTheme.colors.primary)
        }
        Spacer(Modifier.height(12.dp))
        if (controller.photoPicker.supportsCamera) {
            Button(
                onClick = { controller.pickPhoto(fromCamera = true) },
                enabled = !controller.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Take a photo") }
        }
        OutlinedButton(
            onClick = { controller.pickPhoto(fromCamera = false) },
            enabled = !controller.busy,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text(if (controller.photoPicker.supportsCamera) "Choose from gallery" else "Choose a photo file") }
    }

    if (controller.settings.subqKey.isBlank()) {
        Text(
            "Add your SubQ API key in Settings to identify photos.",
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
    BusyRow(controller.busy, controller.busyMessage)
    ErrorText(controller.error)

    if (controller.settings.quizzesCompleted > 0) {
        Spacer(Modifier.height(20.dp))
        Text(
            "Quiz streak: ${controller.settings.quizStreakDays} day(s)  ·  " +
                "Best score: ${controller.settings.bestScore}/5  ·  " +
                "Quizzes done: ${controller.settings.quizzesCompleted}",
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CardScreen(controller: LensenaiController, discovery: Discovery) {
    val bitmap = controller.photoBitmap
    if (bitmap != null) {
        // The photo is the centre of the card: tappable numbered hotspots sit
        // on top of it at the x/y positions the AI returned (0-100%).
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val aspect = bitmap.width.toFloat() / bitmap.height.toFloat()
            val photoWidth = maxWidth
            val photoHeight = maxHeight
            Box(Modifier.fillMaxWidth().aspectRatio(aspect)) {
                Image(
                    bitmap, contentDescription = discovery.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds,
                )
                discovery.hotspots.forEachIndexed { index, hotspot ->
                    val xDp = photoWidth * (hotspot.x / 100f)
                    val yDp = photoHeight * (hotspot.y / 100f)
                    val selected = controller.selectedHotspot == hotspot
                    Box(
                        Modifier.offset(x = xDp - 14.dp, y = yDp - 14.dp).size(28.dp)
                            .background(
                                if (selected) MaterialTheme.colors.secondary else MaterialTheme.colors.primary,
                                CircleShape,
                            )
                            .border(2.dp, Color.White, CircleShape)
                            .clickable { controller.selectHotspot(hotspot, discovery) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${index + 1}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (discovery.hotspots.isNotEmpty()) {
            Text(
                "Tap a numbered dot on the photo to explore that part.",
                fontSize = 13.sp,
                color = Color.Gray,
            )
        }
        AnimatedVisibility(controller.selectedHotspot != null) {
            val hotspot = controller.selectedHotspot
            if (hotspot != null) {
                Card(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    elevation = 4.dp,
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                hotspot.label,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { controller.selectHotspot(null, discovery) }) {
                                Text("Close")
                            }
                        }
                        if (hotspot.detail.isNotBlank()) {
                            Text(hotspot.detail, fontSize = 15.sp)
                        }
                        if (controller.hotspotFactLoading) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 10.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp))
                                Text(
                                    "Finding a live fact…",
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                        if (controller.hotspotFact != null) {
                            Text(
                                "Live from the web",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 10.dp),
                            )
                            Text(controller.hotspotFact!!, fontSize = 14.sp)
                            if (controller.hotspotFactSource != null) {
                                Text(
                                    controller.hotspotFactSource!!,
                                    fontSize = 12.sp,
                                    color = Color.Gray,
                                )
                            }
                        }
                        if (controller.hotspotFactNote != null) {
                            Text(
                                controller.hotspotFactNote!!,
                                fontSize = 13.sp,
                                color = Color.Gray,
                                modifier = Modifier.padding(top = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    Text(discovery.name, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier.border(1.dp, MaterialTheme.colors.primary, MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 4.dp),
    ) { Text(discovery.category, fontSize = 13.sp, color = MaterialTheme.colors.primary) }
    Text(
        "${discovery.description}  ·  ${formatDate(discovery.createdAtEpochMs)}",
        fontSize = 15.sp,
        modifier = Modifier.padding(top = 10.dp),
    )
    if (discovery.wowFact.isNotBlank()) {
        Card(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            backgroundColor = Color(0xFFFFF7ED),
            elevation = 0.dp,
        ) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    "Wow!",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colors.secondary,
                )
                Text(discovery.wowFact, fontSize = 15.sp)
            }
        }
    }

    if (discovery.keyFacts.isNotEmpty()) {
        SectionTitle("Key facts")
        BulletList(discovery.keyFacts)
    }
    if (discovery.howItWorks.isNotBlank()) {
        SectionTitle("How it works")
        Text(discovery.howItWorks, fontSize = 15.sp)
    }
    if (discovery.history.isNotBlank()) {
        SectionTitle("History")
        Text(discovery.history, fontSize = 15.sp)
    }
    if (discovery.funFacts.isNotEmpty()) {
        SectionTitle("Fun facts")
        BulletList(discovery.funFacts)
    }
    if (discovery.webFacts.isNotEmpty()) {
        SectionTitle("From the web")
        BulletList(discovery.webFacts)
        if (discovery.webSources.isNotEmpty()) {
            Text("Sources:", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
            for (source in discovery.webSources) {
                Text(source, fontSize = 12.sp, color = Color.Gray)
            }
        }
    } else if (controller.settings.contextKey.isBlank()) {
        Text(
            "Tip: add a context.dev key in Settings and the next identification will include live web facts.",
            fontSize = 13.sp,
            color = Color.Gray,
            modifier = Modifier.padding(top = 16.dp),
        )
    }

    Spacer(Modifier.height(20.dp))
    Button(
        onClick = { controller.startQuiz(discovery) },
        enabled = !controller.busy,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Quiz me — 5 questions") }
    OutlinedButton(
        onClick = { controller.shareDiscovery(discovery) },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) { Text("Share this card") }
    if (controller.shareNote != null) {
        Text(controller.shareNote!!, fontSize = 13.sp, color = CorrectGreen, modifier = Modifier.padding(top = 6.dp))
    }
    OutlinedButton(
        onClick = { controller.newPhoto() },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) { Text("Identify something else") }
    Text("Saved to History.", fontSize = 13.sp, color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
    BusyRow(controller.busy, controller.busyMessage)
    ErrorText(controller.error)
}

@Composable
private fun QuizScreen(controller: LensenaiController, discovery: Discovery) {
    Text("Quiz: ${discovery.name}", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    if (controller.quizFinished) {
        Spacer(Modifier.height(16.dp))
        Text(
            "You scored ${controller.quizScore} / ${controller.quizQuestions.size}",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "Quiz streak: ${controller.settings.quizStreakDays} day(s)  ·  " +
                "Best score: ${controller.settings.bestScore}/5  ·  " +
                "Quizzes done: ${controller.settings.quizzesCompleted}",
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { controller.go(Screen.Card(discovery)) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Back to the card") }
        OutlinedButton(
            onClick = { controller.shareQuizResult(discovery) },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text("Share my score") }
        if (controller.shareNote != null) {
            Text(controller.shareNote!!, fontSize = 13.sp, color = CorrectGreen, modifier = Modifier.padding(top = 6.dp))
        }
        OutlinedButton(
            onClick = { controller.newPhoto() },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text("Identify something else") }
        return
    }
    val question = controller.quizQuestions.getOrNull(controller.quizIndex)
    if (question == null) {
        Text("No questions loaded.", modifier = Modifier.padding(top = 16.dp))
        return
    }
    Spacer(Modifier.height(12.dp))
    LinearProgressIndicator(
        progress = controller.quizIndex.toFloat() / controller.quizQuestions.size.toFloat(),
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "Question ${controller.quizIndex + 1} of ${controller.quizQuestions.size}",
        fontSize = 14.sp,
        color = Color.Gray,
        modifier = Modifier.padding(top = 8.dp),
    )
    Text(question.question, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
    Spacer(Modifier.height(12.dp))
    val selected = controller.quizSelected
    for ((index, option) in question.options.withIndex()) {
        val bg = when {
            selected == null -> MaterialTheme.colors.surface
            index == question.answerIndex -> CorrectGreen
            index == selected -> WrongRed
            else -> MaterialTheme.colors.surface
        }
        val fg = if (selected != null && (index == question.answerIndex || index == selected)) Color.White else MaterialTheme.colors.onSurface
        Button(
            onClick = { controller.answerQuiz(index) },
            enabled = selected == null,
            colors = ButtonDefaults.buttonColors(backgroundColor = bg, contentColor = fg),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        ) { Text(option, modifier = Modifier.fillMaxWidth()) }
    }
    if (selected != null) {
        if (question.explanation.isNotBlank()) {
            Text(question.explanation, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { controller.nextQuizQuestion() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (controller.quizIndex + 1 >= controller.quizQuestions.size) "See my score" else "Next question")
        }
    }
    BusyRow(controller.busy, controller.busyMessage)
    ErrorText(controller.error)
}

@Composable
private fun HistoryScreen(controller: LensenaiController) {
    Text("History", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text("Your saved discoveries — viewable offline.", fontSize = 14.sp, color = Color.Gray)
    Spacer(Modifier.height(12.dp))
    if (controller.history.isEmpty()) {
        Text("No discoveries yet. Identify your first photo!", modifier = Modifier.padding(top = 16.dp))
        return
    }
    for (discovery in controller.history) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clickable { controller.openDiscovery(discovery) },
            elevation = 2.dp,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(discovery.name, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${discovery.category}  ·  ${formatDate(discovery.createdAtEpochMs)}",
                        fontSize = 13.sp,
                        color = Color.Gray,
                    )
                }
                TextButton(onClick = { controller.deleteDiscovery(discovery) }) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun SettingsScreen(controller: LensenaiController) {
    var subqKey by remember { mutableStateOf(controller.settings.subqKey) }
    var contextKey by remember { mutableStateOf(controller.settings.contextKey) }
    var showSubq by remember { mutableStateOf(false) }
    var showContext by remember { mutableStateOf(false) }
    var savedNote by remember { mutableStateOf(false) }

    Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text(
        "Your API keys are stored only on this device, in the app's own files. " +
            "They are sent only to the provider you got them from — never anywhere else, never in code.",
        fontSize = 14.sp,
        modifier = Modifier.padding(top = 6.dp),
    )

    SectionTitle("SubQ Savant key")
    Text("Used to identify photos and write quiz questions. Model: subq-savant-1.4. Get a key at subq.ai.", fontSize = 13.sp, color = Color.Gray)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        TextField(
            value = subqKey,
            onValueChange = { subqKey = it; savedNote = false },
            placeholder = { Text("sk-…") },
            singleLine = true,
            visualTransformation = if (showSubq) VisualTransformation.None else PasswordVisualTransformation(),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { showSubq = !showSubq }) { Text(if (showSubq) "Hide" else "Show") }
    }

    SectionTitle("context.dev key")
    Text("Used to enrich cards with live facts from the web. Optional — cards still work without it. Get a key at context.dev.", fontSize = 13.sp, color = Color.Gray)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        TextField(
            value = contextKey,
            onValueChange = { contextKey = it; savedNote = false },
            placeholder = { Text("ctx-…") },
            singleLine = true,
            visualTransformation = if (showContext) VisualTransformation.None else PasswordVisualTransformation(),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { showContext = !showContext }) { Text(if (showContext) "Hide" else "Show") }
    }

    Spacer(Modifier.height(16.dp))
    Button(
        onClick = { controller.saveSettings(subqKey, contextKey); savedNote = true },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Save keys") }
    if (savedNote) {
        Text("Saved on this device.", fontSize = 14.sp, color = CorrectGreen, modifier = Modifier.padding(top = 8.dp))
    }
    TextButton(
        onClick = { controller.clearKeys(); subqKey = ""; contextKey = ""; savedNote = false },
        modifier = Modifier.padding(top = 8.dp),
    ) { Text("Clear keys") }

    SectionTitle("Your quiz stats")
    Text(
        "Quizzes completed: ${controller.settings.quizzesCompleted}\n" +
            "Best score: ${controller.settings.bestScore}/5\n" +
            "Current streak: ${controller.settings.quizStreakDays} day(s)",
        fontSize = 15.sp,
    )
}
