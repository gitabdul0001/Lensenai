/**
 * Platform bits that are too small for their own file.
 *
 * The shared module holds ~all of the app (UI, API calls, storage, quiz
 * logic); only these one-liner platform hooks live in androidMain and
 * desktopMain, which is what keeps the shared-code share high.
 */

/** Copy [text] to the system clipboard (used for shareable results). */
expect fun copyToClipboard(text: String)
