package app.morphe.patches.facebook.media.pip

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patches.facebook.downloads.reel.MoreSheet
import app.morphe.util.singleOrPatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference

private const val CONTEXT = "Landroid/content/Context;"
private const val PATCH = "Download any reel"

internal class SheetContext(val parameter: Int, val type: String, val field: FieldReference)

internal fun BytecodePatchContext.sheetContext(sheet: MoreSheet): SheetContext {
    val parameters = sheet.builder.parameterTypes.map(CharSequence::toString)
    val found = parameters.withIndex().mapNotNull { (index, type) ->
        val fields = classDefByOrNull(type)?.fields?.filter {
            it.type == CONTEXT && !AccessFlags.STATIC.isSet(it.accessFlags)
        }.orEmpty()
        fields.singleOrNull()?.let { SheetContext(index, type, ImmutableFieldReference(type, it.name, CONTEXT)) }
    }
    val type = found.map { it.type }.distinct().singleOrPatchException("$PATCH: the one kind of parameter of the More sheet builder that keeps one Context")
    return found.first { it.type == type }
}
