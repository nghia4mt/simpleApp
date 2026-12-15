package app.morphe.patches.facebook.privacy

import app.morphe.patcher.patch.patch
import app.morphe.patches.facebook.ads.telemetry.blockAdTelemetryPatch
import app.morphe.patches.facebook.misc.analytics.holdAnalyticsUploadsPatch
import app.morphe.patches.facebook.misc.extension.enableStatus
import app.morphe.patches.facebook.misc.extension.facebookExtensionPatch
import app.morphe.patches.facebook.misc.settings.settingsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.executeBytecode

@Suppress("unused")
val blockTrackersPatch = patch(
    name = "Block trackers",
    description = "Blocks Facebook ad telemetry, advertising ID reporting, background analytics uploads, " +
        "Papaya on-device learning, camera roll cloud processing, and always-on motion sensors.",
    default = true,
) {
    category("Privacy")
    compatibleWith(*AppCompatibilities.facebook())
    dependsOn(
        settingsPatch,
        facebookExtensionPatch,
        blockAdTelemetryPatch,
        holdAnalyticsUploadsPatch,
    )

    executeBytecode {
        enableStatus("blockTrackers")
    }
}
