package app.morphe.patches.facebook.media.taptoplay

import app.morphe.patches.facebook.feed.holdsString
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method

internal const val FB_SHORTS = "isFbShorts"
internal const val GROOT_PLAY = "FbGrootPlayer.play"

internal fun grootPlays(owner: ClassDef): List<Method> = owner.methods.filter {
    !AccessFlags.STATIC.isSet(it.accessFlags) && it.returnType == "V" &&
        it.parameterTypes.size == 1 && holdsString(it, GROOT_PLAY)
}
