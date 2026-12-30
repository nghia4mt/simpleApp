package app.morphe.patches.facebook.stories.anonymous

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31i
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeenFieldReadTest {
    private val tree = "Lcom/facebook/graphservice/tree/TreeJNI;"
    private val extension = "Lapp/morphe/extension/facebook/stories/AnonymousStories;"
    private val getter = ImmutableMethodReference(
        tree,
        "getBooleanValue",
        listOf("I"),
        "Z",
    )

    @Test
    fun `range seen-field reads keep their contiguous registers`() {
        val instructions = listOf(
            ImmutableInstruction31i(Opcode.CONST, 13, "is_seen_by_viewer".hashCode()),
            ImmutableInstruction3rc(Opcode.INVOKE_VIRTUAL_RANGE, 12, 2, getter),
        )

        assertEquals(
            "invoke-static/range { v12 .. v13 }, $extension->isSeen(Ljava/lang/Object;I)Z",
            seenFieldReadReplacement(instructions, 1),
        )
    }

    @Test
    fun `ordinary seen-field reads retain their explicit registers`() {
        val instructions = listOf(
            ImmutableInstruction31i(Opcode.CONST, 4, "is_bucket_seen_by_viewer".hashCode()),
            ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 6, 4, 0, 0, 0, getter),
        )

        assertEquals(
            "invoke-static { v6, v4 }, $extension->isSeen(Ljava/lang/Object;I)Z",
            seenFieldReadReplacement(instructions, 1),
        )
    }

    @Test
    fun `other tree boolean fields are left unchanged`() {
        val instructions = listOf(
            ImmutableInstruction31i(Opcode.CONST, 4, "is_online".hashCode()),
            ImmutableInstruction3rc(Opcode.INVOKE_VIRTUAL_RANGE, 6, 2, getter),
        )

        assertNull(seenFieldReadReplacement(instructions, 1))
    }
}
