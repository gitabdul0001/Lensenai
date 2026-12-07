import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64 as AndroidBase64
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

object AndroidStorage {
    lateinit var dir: String
    lateinit var appContext: android.content.Context
}

actual fun copyToClipboard(text: String) {
    val clipboard = AndroidStorage.appContext.getSystemService(
        android.content.Context.CLIPBOARD_SERVICE,
    ) as android.content.ClipboardManager
    clipboard.setPrimaryClip(
        android.content.ClipData.newPlainText("Lensenai", text),
    )
}

actual fun storageDirPath(): String = AndroidStorage.dir

private fun file(name: String): File = File(AndroidStorage.dir, name)

actual fun readTextFile(name: String): String? =
    file(name).takeIf { it.exists() }?.readText()

actual fun writeTextFile(name: String, content: String) {
    file(name).apply { parentFile?.mkdirs() }.writeText(content)
}

actual fun writeBytesFile(name: String, bytes: ByteArray) {
    file(name).apply { parentFile?.mkdirs() }.writeBytes(bytes)
}

actual fun readBytesFile(name: String): ByteArray? =
    file(name).takeIf { it.exists() }?.readBytes()

actual fun deleteStoredFile(name: String) {
    file(name).takeIf { it.exists() }?.delete()
}

actual fun currentTimeMs(): Long = System.currentTimeMillis()

actual fun decodeImageBitmap(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

actual fun prepareImageForUpload(bytes: ByteArray): ByteArray {
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
    val scale = minOf(1f, 1024f / maxOf(bmp.width, bmp.height).toFloat())
    val w = (bmp.width * scale).toInt().coerceAtLeast(1)
    val h = (bmp.height * scale).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(bmp, w, h, true)
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
    return out.toByteArray()
}

actual fun encodeBase64(bytes: ByteArray): String =
    AndroidBase64.encodeToString(bytes, AndroidBase64.NO_WRAP)

/** Camera + gallery picker backed by Activity Result launchers. */
class AndroidPhotoPicker(private val activity: ComponentActivity) : PhotoPicker {
    override val supportsCamera: Boolean = true

    private var photoContinuation: kotlin.coroutines.Continuation<ByteArray?>? = null
    private var permissionContinuation: kotlin.coroutines.Continuation<Boolean>? = null
    private var photoFile: File? = null

    private val takePictureLauncher = activity.registerForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { ok ->
        val cont = photoContinuation
        photoContinuation = null
        cont?.resume(if (ok) photoFile?.takeIf { it.exists() }?.readBytes() else null)
    }

    private val getContentLauncher = activity.registerForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        val cont = photoContinuation
        photoContinuation = null
        cont?.resume(uri?.let { readUriBytes(it) })
    }

    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted: Boolean ->
        val cont = permissionContinuation
        permissionContinuation = null
        cont?.resume(granted)
    }

    private fun readUriBytes(uri: Uri): ByteArray? =
        activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    override suspend fun takePhoto(): ByteArray? {
        if (!hasCameraPermission()) {
            val granted = suspendCancellableCoroutine<Boolean> { cont ->
                permissionContinuation = cont
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
            if (!granted) return null
        }
        return suspendCancellableCoroutine { cont ->
            photoContinuation = cont
            val file = File(activity.cacheDir, "lensenai-capture.jpg").also { photoFile = it }
            val uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                file,
            )
            takePictureLauncher.launch(uri)
        }
    }

    override suspend fun pickFromGallery(): ByteArray? =
        suspendCancellableCoroutine { cont ->
            photoContinuation = cont
            getContentLauncher.launch("image/*")
        }
}

@Composable
fun MainView(photoPicker: PhotoPicker) = App(photoPicker)
