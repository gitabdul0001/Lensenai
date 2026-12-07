import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Graphics2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

actual fun storageDirPath(): String =
    File(System.getProperty("user.home"), ".lensenai").absolutePath

private fun storageDir(): File = File(storageDirPath()).apply { mkdirs() }

private fun file(name: String): File = File(storageDir(), name)

actual fun readTextFile(name: String): String? =
    file(name).takeIf { it.exists() }?.readText()

actual fun writeTextFile(name: String, content: String) {
    file(name).writeText(content)
}

actual fun writeBytesFile(name: String, bytes: ByteArray) {
    file(name).writeBytes(bytes)
}

actual fun readBytesFile(name: String): ByteArray? =
    file(name).takeIf { it.exists() }?.readBytes()

actual fun deleteStoredFile(name: String) {
    file(name).takeIf { it.exists() }?.delete()
}

actual fun currentTimeMs(): Long = System.currentTimeMillis()

actual fun copyToClipboard(text: String) {
    val selection = java.awt.datatransfer.StringSelection(text)
    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(selection, null)
}

actual fun decodeImageBitmap(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap? =
    ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()

actual fun prepareImageForUpload(bytes: ByteArray): ByteArray {
    val src: BufferedImage = ImageIO.read(ByteArrayInputStream(bytes)) ?: return bytes
    val scale = minOf(1.0, 1024.0 / maxOf(src.width, src.height).toDouble())
    val w = (src.width * scale).toInt().coerceAtLeast(1)
    val h = (src.height * scale).toInt().coerceAtLeast(1)
    val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g: Graphics2D = out.createGraphics()
    g.drawImage(src, 0, 0, w, h, null)
    g.dispose()
    val baos = ByteArrayOutputStream()
    ImageIO.write(out, "jpg", baos)
    return baos.toByteArray()
}

actual fun encodeBase64(bytes: ByteArray): String =
    java.util.Base64.getEncoder().encodeToString(bytes)

/** Desktop photo picker: a Swing file chooser (no camera on desktop). */
class DesktopPhotoPicker : PhotoPicker {
    override val supportsCamera: Boolean = false

    override suspend fun pickFromGallery(): ByteArray? = withContext(Dispatchers.IO) {
        val chooser = JFileChooser().apply {
            dialogTitle = "Choose a photo"
            fileFilter = FileNameExtensionFilter(
                "Images",
                "jpg", "jpeg", "png", "webp", "bmp",
            )
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            chooser.selectedFile?.takeIf { it.exists() }?.readBytes()
        } else {
            null
        }
    }

    override suspend fun takePhoto(): ByteArray? = null
}

@Composable
fun MainView(photoPicker: PhotoPicker) = App(photoPicker)
