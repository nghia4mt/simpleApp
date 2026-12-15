package app.morphe.patches.facebook.media.buffer

import app.morphe.util.ControlFlow
import com.android.tools.smali.dexlib2.iface.Method

internal fun jumpTargets(method: Method): Set<Int> {
    val flow = ControlFlow.of(method)
    val targets = mutableSetOf<Int>()
    for (from in flow.normal.indices) {
        flow.normal[from].filterTo(targets) { it != from + 1 }
        targets += flow.exceptional[from]
    }
    return targets
}
