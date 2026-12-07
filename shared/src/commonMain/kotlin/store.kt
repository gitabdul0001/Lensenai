import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Platform file access. Implementations live in androidMain / desktopMain. */
expect fun storageDirPath(): String
expect fun readTextFile(name: String): String?
expect fun writeTextFile(name: String, content: String)
expect fun writeBytesFile(name: String, bytes: ByteArray)
expect fun readBytesFile(name: String): ByteArray?
expect fun deleteStoredFile(name: String)

private val storeJson = Json { ignoreUnknownKeys = true; isLenient = true }

private const val HISTORY_FILE = "history.json"
private const val SETTINGS_FILE = "settings.json"

/** History + settings + photos, all stored as plain files inside the app storage dir. */
object DiscoveryStore {
    fun loadHistory(): List<Discovery> {
        val raw = readTextFile(HISTORY_FILE) ?: return emptyList()
        return try {
            storeJson.decodeFromString<List<Discovery>>(raw)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveHistory(items: List<Discovery>) {
        writeTextFile(HISTORY_FILE, storeJson.encodeToString(items))
    }

    fun loadSettings(): AppSettings {
        val raw = readTextFile(SETTINGS_FILE) ?: return AppSettings()
        return try {
            storeJson.decodeFromString<AppSettings>(raw)
        } catch (e: Exception) {
            AppSettings()
        }
    }

    fun saveSettings(settings: AppSettings) {
        writeTextFile(SETTINGS_FILE, storeJson.encodeToString(settings))
    }

    /** Saves the photo bytes and returns the file name to record on the Discovery. */
    fun savePhoto(id: String, bytes: ByteArray): String {
        val name = "$id.jpg"
        writeBytesFile(name, bytes)
        return name
    }

    fun loadPhotoBytes(fileName: String): ByteArray? = readBytesFile(fileName)

    fun deletePhoto(fileName: String) = deleteStoredFile(fileName)
}

/** Epoch day (UTC) for streak math: days since 1970-01-01. */
fun epochDayOf(epochMs: Long): Long = epochMs / 86_400_000L
