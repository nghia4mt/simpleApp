package app.morphe.patches.gboard.clipboard

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.gboard.misc.extension.sharedExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructionsWithLabels

private const val RUNTIME_CLASS = "Lapp/morphe/extension/gboard/clipboard/ClipboardHistoryRuntime;"
private const val CLIPBOARD_PRUNE_CLASS = "Lfsl;"
private const val CLIPBOARD_LOADER_CLASS = "Lfrc;"

private object ClipboardPruneFingerprint : Fingerprint(
    definingClass = CLIPBOARD_PRUNE_CLASS,
    name = "h",
    returnType = "V",
    parameters = emptyList(),
)

private object ClipboardLoaderFingerprint : Fingerprint(
    definingClass = CLIPBOARD_LOADER_CLASS,
    name = "call",
    returnType = "Ljava/lang/Object;",
    parameters = emptyList(),
)

@Suppress("unused")
val clipboardHistoryPatch = bytecodePatch(
    name = "Keep recent clipboard (Không tự xoá)",
    description = "Disables Gboard's 1-hour clipboard auto-expiry and keeps the most recent 10 " +
        "(configurable: 10/20/30/50) unpinned clipboard items indefinitely. Adapted from GBrams / Gboard-patches.",
) {
    dependsOn(sharedExtensionPatch)

    compatibleWith(*AppCompatibilities.gboard())

    execute {
        val pruneMethod = ClipboardPruneFingerprint.method
        pruneMethod.addInstructionsWithLabels(
            0,
            """
                invoke-static/range { p0 .. p0 }, $RUNTIME_CLASS->handleCustomPrune(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :morphe_clip_prune_stock
                return-void
            """,
            ExternalLabel("morphe_clip_prune_stock", pruneMethod.getInstruction(0)),
        )

        val loaderMethod = ClipboardLoaderFingerprint.method
        loaderMethod.addInstructionsWithLabels(
            0,
            """
                invoke-static/range { p0 .. p0 }, $RUNTIME_CLASS->maybeBuildLoaderResult(Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v0
                if-eqz v0, :morphe_clip_loader_stock
                return-object v0
            """,
            ExternalLabel("morphe_clip_loader_stock", loaderMethod.getInstruction(0)),
        )
    }
}
