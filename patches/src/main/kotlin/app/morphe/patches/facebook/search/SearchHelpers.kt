package app.morphe.patches.facebook.search

import app.morphe.patches.facebook.misc.upsells.IMMUTABLE_LIST
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val PAGE_MODULES = 1
internal const val PAGE_NAME = 4

private const val STRING = "Ljava/lang/String;"
private val PAGE_TAIL = listOf(IMMUTABLE_LIST, IMMUTABLE_LIST, IMMUTABLE_LIST, STRING, STRING, STRING, STRING, "Z", "Z")

internal fun isPageConstructor(constructor: MethodReference): Boolean {
    val parameters = constructor.parameterTypes.map { it.toString() }
    val tail = parameters.drop(1)
    return constructor.name == "<init>" && constructor.returnType == "V" && parameters.firstOrNull()?.startsWith("L") == true &&
        (tail == PAGE_TAIL || tail == PAGE_TAIL.dropLast(1))
}
