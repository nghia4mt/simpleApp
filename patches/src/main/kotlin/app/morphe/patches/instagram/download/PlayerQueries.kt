package app.morphe.patches.instagram.download

import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Document
import org.w3c.dom.Element

private const val PLAYER_ACTION = "android.intent.action.VIEW"
private const val PLAYER_SCHEME = "https"
private const val PLAYER_MIME = "video/*"

private fun Element.childElements(tag: String): List<Element> =
    (0 until childNodes.length)
        .map { childNodes.item(it) }
        .filterIsInstance<Element>()
        .filter { it.tagName == tag }

internal fun ensureVideoPlayerQuery(manifest: Document) {
    val root = manifest.documentElement ?: return
    val queries = root.childElements("queries")
    val alreadyDeclared = queries.any { block ->
        block.childElements("intent").any { intent ->
            intent.childElements("action").any { it.getAttribute("android:name") == PLAYER_ACTION } &&
                intent.childElements("data").any {
                    it.getAttribute("android:scheme") == PLAYER_SCHEME &&
                        it.getAttribute("android:mimeType") == PLAYER_MIME
                }
        }
    }
    if (alreadyDeclared) return

    val block = queries.firstOrNull() ?: manifest.createElement("queries").also(root::appendChild)
    val intent = manifest.createElement("intent")
    intent.appendChild(manifest.createElement("action").apply { setAttribute("android:name", PLAYER_ACTION) })
    intent.appendChild(
        manifest.createElement("data").apply {
            setAttribute("android:scheme", PLAYER_SCHEME)
            setAttribute("android:mimeType", PLAYER_MIME)
        },
    )
    block.appendChild(intent)
}

internal val playerQueriesPatch = patch {
    execute {
        document("AndroidManifest.xml").use(::ensureVideoPlayerQuery)
    }
}
