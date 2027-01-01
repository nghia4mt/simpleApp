package app.morphe.patches.gboard

import app.morphe.patches.gboard.clipboard.clipboardHistoryPatch
import app.morphe.patches.gboard.shortcuts.textShortcutsPatch
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.util.BundleVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GboardPatchesContractTest {

    @Test
    fun `gboard patches declare official compatibility target and signers`() {
        val compat = AppCompatibilities.gboard().single()
        assertEquals("com.google.android.inputmethod.latin", compat.packageName)
        assertTrue(!compat.signatures.isNullOrEmpty())
        assertTrue(compat.targets.any { it.version == AppCompatibilities.GBOARD_1883_VERSION_NAME })
        assertTrue(compat.targets.any { it.version == AppCompatibilities.GBOARD_1884_VERSION_NAME })
    }

    @Test
    fun `gboard patches are instantiable with expected metadata`() {
        assertEquals("Text shortcuts", textShortcutsPatch.name)
        assertTrue(
            "Text shortcuts description must mention text shortcuts",
            textShortcutsPatch.description.orEmpty().contains("text shortcuts", ignoreCase = true),
        )
        assertEquals("Clipboard history retention", clipboardHistoryPatch.name)
        val clipDesc = clipboardHistoryPatch.description.orEmpty()
        assertTrue(
            "Clipboard history retention description must mention auto-deletion",
            clipDesc.contains("auto-deletion", ignoreCase = true),
        )
        assertTrue(
            "Clipboard history retention description must mention 10 items",
            clipDesc.contains("10", ignoreCase = true),
        )
        assertEquals(
            AppCompatibilities.gboard().map { it.packageName },
            clipboardHistoryPatch.compatibility?.map { it.packageName },
        )
    }

    @Test
    fun `gboard exposes only expected public patches`() {
        val removedPatchClasses = listOf(
            "app.morphe.patches.gboard.gestures.SwipeDownHidePatchKt",
            "app.morphe.patches.gboard.privacy.DisableTrackersPatchKt",
        )
        removedPatchClasses.forEach { className ->
            val present = runCatching { Class.forName(className) }.isSuccess
            assertFalse("Removed Gboard patch must not be bundled: $className", present)
        }

        assertEquals(
            "Gboard bundle must contain only Clipboard history retention and Text shortcuts plus internal dependencies",
            setOf(
                "ClipboardHistoryPatchKt",
                "SharedExtensionPatchKt",
                "SignatureBypassPatchKt",
                "TextShortcutsPatchKt",
            ),
            compiledGboardPatchClasses(),
        )
    }

    @Test
    fun `bundle verifier includes gboard extension payload`() {
        assertTrue(
            "BundleVerifier must verify extensions/gboard.mpe",
            "extensions/gboard.mpe" in BundleVerifier.DEX_PAYLOADS,
        )
    }

    @Test
    fun `gboard extension source keeps expected feature packages`() {
        val sourceRoot = gboardExtensionMainSource()
        val packages = sourceRoot.listFiles { file -> file.isDirectory }
            .orEmpty()
            .map { it.name }
            .toSet()
        assertEquals(
            "Gboard extension must only contain the expected packages (clipboard, settings, shortcuts)",
            setOf("clipboard", "settings", "shortcuts"),
            packages,
        )
    }

    @Test
    fun `gboard extension source has no leftover removed patch settings`() {
        val sourceRoot = gboardExtensionMainSource()
        val sourceFiles = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "java" }
            .toList()

        val removedUiLabels = listOf(
            "Keep recent clipboard",
            "Swipe down to hide",
            "Disable Google & Gboard trackers",
            "Lưu clipboard không tự xoá",
            "Vuốt xuống để ẩn bàn phím",
            "Chặn trình theo dõi",
            "Auto-expand on Space",
            "Habit learning",
            "Learned habit data",
            "Habit data",
            "PERSONAL LEARNING OVERVIEW",
            "Clear learned habit data",
        )
        sourceFiles.forEach { file ->
            val text = file.readText()
            removedUiLabels.forEach { label ->
                assertFalse(
                    "Removed patch UI label must not remain in ${file.name}: $label",
                    text.contains(label),
                )
            }
        }

        val legacyKeys = listOf(
            "trackers_disabled",
            "clipboard_keep_enabled",
            "clipboard_max_count",
            "swipe_down_hide_enabled",
            "text_shortcuts_auto_expand",
            "habit_learning_enabled",
        )
        sourceFiles
            .filter { it.name != "GboardSettings.java" }
            .forEach { file ->
                val text = file.readText()
                legacyKeys.forEach { key ->
                    assertFalse(
                        "Removed patch preference key must only appear in the GboardSettings purge list: " +
                            "$key in ${file.name}",
                        text.contains(key),
                    )
                }
                assertFalse(
                    "Removed habit data filename must only appear in the GboardSettings purge list: " +
                        "simpleapp_gboard_habits in ${file.name}",
                    text.contains("simpleapp_gboard_habits"),
                )
            }

        val settingsSource = File(sourceRoot, "settings/GboardSettings.java").readText()
        assertTrue(
            "GboardSettings must purge the removed habit data file",
            settingsSource.contains("simpleapp_gboard_habits.json"),
        )
        assertTrue(
            "GboardSettings must purge the removed habit backup file",
            settingsSource.contains("simpleapp_gboard_habits.json.bak"),
        )

        val removedRuntimeTokens = listOf(
            "HabitLearner",
            "GboardHabitsUi",
            "isHabitLearningEnabled",
            "setHabitLearningEnabled",
            "isAutoExpandOnSpace",
            "setAutoExpandOnSpace",
        )
        sourceFiles.forEach { file ->
            val text = file.readText()
            removedRuntimeTokens.forEach { token ->
                assertFalse(
                    "Removed Gboard runtime/setting token must not remain: $token in ${file.name}",
                    text.contains(token),
                )
            }
        }

        val settingsUi = File(
            sourceRoot,
            "settings/GboardSettingsUi.java",
        ).readText()
        listOf("clipboard", "swipe", "tracker", "habit").forEach { token ->
            assertFalse(
                "Removed patch settings entry must not remain in GboardSettingsUi.java: $token",
                settingsUi.contains(token, ignoreCase = true),
            )
        }
    }

    private fun gboardExtensionMainSource(): File {
        var dir = File(System.getProperty("user.dir")!!).absoluteFile
        while (!File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile
                ?: error("Could not locate repository root from ${System.getProperty("user.dir")}")
        }
        val sourceRoot = File(
            dir,
            "extensions/gboard/src/main/java/app/morphe/extension/gboard",
        )
        require(sourceRoot.isDirectory) { "Gboard extension source directory is missing: $sourceRoot" }
        return sourceRoot
    }

    private fun compiledGboardPatchClasses(): Set<String> {
        val packageUrls = GboardPatchesContractTest::class.java.classLoader
            .getResources("app/morphe/patches/gboard")
            .toList()
        require(packageUrls.isNotEmpty()) { "Gboard patch package is missing from the test classpath" }
        return packageUrls.flatMap { url ->
            require(url.protocol == "file") { "Expected a directory classpath entry, got $url" }
            File(url.toURI()).walkTopDown()
                .filter { it.isFile && it.name.endsWith("PatchKt.class") }
                .map { it.name.removeSuffix(".class") }
                .toList()
        }.toSet()
    }
}
