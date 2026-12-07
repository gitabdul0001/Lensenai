import androidx.compose.ui.graphics.ImageBitmap

/** Decode photo bytes into something Compose can draw, or null if unreadable. */
expect fun decodeImageBitmap(bytes: ByteArray): ImageBitmap?

/** Downscale a photo to at most 1024 px on its long edge and re-encode as JPEG
 *  (quality ~80) so the upload to the vision model stays small and fast. */
expect fun prepareImageForUpload(bytes: ByteArray): ByteArray

/** Standard Base64 (no line breaks) for the image_url data payload. */
expect fun encodeBase64(bytes: ByteArray): String

/** What the user can do to get a photo on this platform. */
interface PhotoPicker {
    val supportsCamera: Boolean
    suspend fun pickFromGallery(): ByteArray?
    suspend fun takePhoto(): ByteArray?
}
