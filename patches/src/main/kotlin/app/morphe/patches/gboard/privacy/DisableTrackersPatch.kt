package app.morphe.patches.gboard.privacy

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.gboard.misc.extension.sharedExtensionPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.addInstructions
import app.morphe.util.addInstructionsWithLabels
import app.morphe.util.cloneMutableAndPreserveParameters
import app.morphe.util.findMutableMethodOf
import app.morphe.util.getReference
import app.morphe.util.numberOfParameterRegistersLogical
import app.morphe.util.releaseResourceTable
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Element

private const val BLOCKER_CLASS = "Lapp/morphe/extension/gboard/privacy/GboardTrackerBlocker;"

private val DISABLED_TRACKER_COMPONENTS = setOf(
    "com.google.android.gms.learning.internal.training.InAppTrainingService",
    "com.google.android.gms.learning.internal.training.InAppJobService",
    "com.google.android.apps.inputmethod.libs.trainingcache.examplestoreservice.ExampleStoreServiceMultiplexer",
    "com.google.android.apps.inputmethod.libs.trainingcache.replaycache.precomputedfeature.speech.examplestoreservice.SpeechPrecomputedFeatureExampleStoreService",
    "com.google.android.apps.inputmethod.libs.trainingcache.replaycache.sanitycheckeval.nwpp13n.examplestoreservice.NwpSanityCheckEvalExampleStoreService",
    "com.google.android.libraries.inputmethod.trainingcache.localcomputation.LocalComputationResultHandlingService",
    "com.google.android.libraries.inputmethod.trainingcache.trainer.dynamictrainer.FederatedResultHandlingService",
    "com.google.android.libraries.performance.primes.transmitter.LifeboatReceiver",
    "com.google.android.libraries.phenotype.client.stable.PhenotypeUpdateBackgroundBroadcastReceiver",
    "com.google.android.libraries.phenotype.client.stable.AccountRemovedBroadcastReceiver",
    "com.google.android.libraries.inputmethod.accounts.checker.AccountsCapabilitiesChangedReceiver",
    "com.google.android.libraries.appdoctor.AppDoctorReceiver",
    "androidx.work.impl.diagnostics.DiagnosticsReceiver",
)

private val disableTrackersManifestPatch = patch {
    execute {
        document("AndroidManifest.xml").use { xml ->
            listOf("service", "receiver").forEach { tag ->
                val nodes = xml.getElementsByTagName(tag)
                for (i in 0 until nodes.length) {
                    val element = nodes.item(i) as? Element ?: continue
                    val name = element.getAttribute("android:name")
                    if (name in DISABLED_TRACKER_COMPONENTS) {
                        element.setAttribute("android:enabled", "false")
                    }
                }
            }
        }
        releaseResourceTable()
    }
}

private object InAppJobServiceOnStartFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/gms/learning/internal/training/InAppJobService;",
    name = "onStartJob",
    returnType = "Z",
    parameters = listOf("Landroid/app/job/JobParameters;"),
)

private object LifeboatReceiverOnReceiveFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/libraries/performance/primes/transmitter/LifeboatReceiver;",
    name = "onReceive",
    returnType = "V",
    parameters = listOf("Landroid/content/Context;", "Landroid/content/Intent;"),
)

private object PhenotypeReceiverOnReceiveFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/libraries/phenotype/client/stable/PhenotypeUpdateBackgroundBroadcastReceiver;",
    name = "onReceive",
    returnType = "V",
    parameters = listOf("Landroid/content/Context;", "Landroid/content/Intent;"),
)

private object WorkManagerSystemJobScheduleFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf("Unable to schedule work ID "),
)

private fun MutableMethod.guardIfTrackersDisabled(earlyReturnInstructions: (scratch: Int) -> String) {
    val scratch = implementation?.registerCount ?: return
    val guardIndex = numberOfParameterRegistersLogical
    val guarded = cloneMutableAndPreserveParameters()
    guarded.addInstructionsWithLabels(
        guardIndex,
        """
            invoke-static {}, $BLOCKER_CLASS->isTrackersDisabled()Z
            move-result v$scratch
            if-eqz v$scratch, :morphe_trackers_allowed
            ${earlyReturnInstructions(scratch)}
        """,
        ExternalLabel("morphe_trackers_allowed", guarded.getInstruction(guardIndex)),
    )
}

@Suppress("unused")
val disableTrackersPatch = bytecodePatch(
    name = "Disable Google & Gboard trackers",
    description = "Disables Google/Gboard background telemetry, federated training (:train), " +
        "Primes (:primes_lifeboat), Phenotype background receivers, and periodic WorkManager trackers. " +
        "Adapted from GBrams.",
) {
    dependsOn(
        sharedExtensionPatch,
        disableTrackersManifestPatch,
    )

    compatibleWith(*AppCompatibilities.gboard())

    execute {
        // 1. Hook Application.onCreate() to cancel persisted background tracker jobs on startup.
        val appCandidates = listOf(
            "Lcom/google/android/apps/inputmethod/latin/HiltLatinApp;",
            "Lcom/google/android/apps/inputmethod/latin/LatinApp;",
            "Lcom/google/android/apps/inputmethod/latin/Application;",
        )
        var cursorType: String? = appCandidates.firstOrNull { classDefByOrNull(it) != null }
        var hookedApp = false
        while (cursorType != null && cursorType != "Landroid/app/Application;" && !hookedApp) {
            val classDef = classDefByOrNull(cursorType) ?: break
            val onCreate = classDef.methods.firstOrNull {
                it.name == "onCreate" && it.parameterTypes.isEmpty() && it.returnType == "V"
            }
            if (onCreate != null) {
                val mutable = mutableClassDefBy(cursorType).findMutableMethodOf(onCreate)
                val instructions = mutable.implementation?.instructions
                val retIdx = instructions?.indexOfLast { it.opcode == Opcode.RETURN_VOID } ?: -1
                if (retIdx >= 0) {
                    mutable.addInstructions(
                        retIdx,
                        "invoke-static { p0 }, $BLOCKER_CLASS->onApplicationCreate(Landroid/app/Application;)V",
                    )
                    hookedApp = true
                }
            }
            cursorType = classDef.superclass
        }

        // 2. Block GMS Brella InAppJobService.
        InAppJobServiceOnStartFingerprint.methodOrNull?.guardIfTrackersDisabled { scratch ->
            """
                const/4 v$scratch, 0x0
                invoke-virtual { p0, p1, v$scratch }, Lcom/google/android/gms/learning/internal/training/InAppJobService;->jobFinished(Landroid/app/job/JobParameters;Z)V
                return v$scratch
            """
        }

        // 3. Block Primes LifeboatReceiver & Phenotype background receiver.
        LifeboatReceiverOnReceiveFingerprint.methodOrNull?.guardIfTrackersDisabled { "return-void" }
        PhenotypeReceiverOnReceiveFingerprint.methodOrNull?.guardIfTrackersDisabled { "return-void" }

        // 4. Intercept WorkManager SystemJobScheduler.scheduleInternal(WorkSpec, int) to block
        //    telemetry/cleanup/training workers while keeping user-initiated dictionary downloads.
        WorkManagerSystemJobScheduleFingerprint.methodOrNull?.let { method ->
            val instructions = method.implementation?.instructions ?: return@let
            val scheduleIndex = instructions.indexOfFirst { insn ->
                insn.opcode == Opcode.INVOKE_VIRTUAL &&
                    insn.getReference<MethodReference>()?.let {
                        it.definingClass == "Landroid/app/job/JobScheduler;" && it.name == "schedule"
                    } == true
            }
            if (scheduleIndex <= 0) return@let

            // Find the WorkSpec.workerClassName String field read before JobScheduler.schedule,
            // or fall back to checking the JobInfo service/extras via JobScheduler.
            val workerFieldInsn = instructions.subList(0, scheduleIndex).lastOrNull { insn ->
                insn.opcode == Opcode.IGET_OBJECT &&
                    insn.getReference<FieldReference>()?.type == "Ljava/lang/String;" &&
                    insn.getReference<FieldReference>()?.definingClass == method.parameterTypes.firstOrNull()
            } as? TwoRegisterInstruction

            if (workerFieldInsn != null) {
                val workerReg = workerFieldInsn.registerA
                val idxAfterField = instructions.indexOf(workerFieldInsn as com.android.tools.smali.dexlib2.iface.instruction.Instruction) + 1
                val scratch = method.implementation?.registerCount ?: return@let
                val guarded = method.cloneMutableAndPreserveParameters()
                guarded.addInstructionsWithLabels(
                    idxAfterField,
                    """
                        invoke-static { v$workerReg }, $BLOCKER_CLASS->shouldAllowWorkManagerJob(Ljava/lang/String;)Z
                        move-result v$scratch
                        if-nez v$scratch, :morphe_wm_allowed
                        return-void
                    """,
                    ExternalLabel("morphe_wm_allowed", guarded.getInstruction(idxAfterField)),
                )
            } else {
                val scratch = method.implementation?.registerCount ?: return@let
                val guarded = method.cloneMutableAndPreserveParameters()
                guarded.addInstructionsWithLabels(
                    scheduleIndex,
                    """
                        invoke-static {}, $BLOCKER_CLASS->isTrackersDisabled()Z
                        move-result v$scratch
                        if-nez v$scratch, :morphe_wm_allowed
                        return-void
                    """,
                    ExternalLabel("morphe_wm_allowed", guarded.getInstruction(scheduleIndex)),
                )
            }
        }
    }
}
