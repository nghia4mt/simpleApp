package app.morphe.util

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FindFieldFromToStringTest {
    private val sbAppendString = ImmutableMethodReference(
        "Ljava/lang/StringBuilder;",
        "append",
        listOf("Ljava/lang/String;"),
        "Ljava/lang/StringBuilder;",
    )
    private val sbAppendObject = ImmutableMethodReference(
        "Ljava/lang/StringBuilder;",
        "append",
        listOf("Ljava/lang/Object;"),
        "Ljava/lang/StringBuilder;",
    )
    private val sbToString = ImmutableMethodReference(
        "Ljava/lang/StringBuilder;",
        "toString",
        emptyList(),
        "Ljava/lang/String;",
    )
    private val stringValueOfObject = ImmutableMethodReference(
        "Ljava/lang/String;",
        "valueOf",
        listOf("Ljava/lang/Object;"),
        "Ljava/lang/String;",
    )

    private val swipeField = ImmutableFieldReference("Lxoo;", "k", "Loq;")
    private val decoratorsField = ImmutableFieldReference("Lxoo;", "s", "Lbbve;")
    private val identifierField = ImmutableFieldReference("Lxoo;", "p", "Ljava/lang/String;")
    private val heightField = ImmutableFieldReference("Lxoo;", "d", "Ljava/lang/Integer;")
    private val getterMethod = ImmutableMethodReference("Lxoo;", "c", emptyList(), "Lbbve;")

    private fun buildToStringMethod(
        instructions: List<com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction>,
        registerCount: Int = 20,
    ) = ImmutableMethod(
        "Lxoo;",
        "toString",
        emptyList(),
        "Ljava/lang/String;",
        AccessFlags.PUBLIC.value or AccessFlags.FINAL.value,
        null,
        null,
        ImmutableMethodImplementation(registerCount, instructions, null, null),
    )

    @Test
    fun `resolves fields through move-object and String valueOf chains`() {
        val method = buildToStringMethod(
            listOf(
                // v1 = this.k; v18 = v1; v5 = String.valueOf(v18) (range invoke)
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 1, 9, swipeField),
                ImmutableInstruction22x(Opcode.MOVE_OBJECT_FROM16, 18, 1),
                ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE, 18, 1, stringValueOfObject),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 5),
                // v12 = String.valueOf(this.s) (35c invoke)
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 12, 9, decoratorsField),
                ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 12, 0, 0, 0, 0, stringValueOfObject),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 12),
                // sb.append(", horizontalCollectionSwipeProtector=").append(v5)
                ImmutableInstruction21c(
                    Opcode.CONST_STRING,
                    1,
                    ImmutableStringReference(", horizontalCollectionSwipeProtector="),
                ),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 1, 0, 0, 0, sbAppendString),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 5, 0, 0, 0, sbAppendString),
                // sb.append(", globalCommandEventDataDecoratorsInternal=").append(v12)
                ImmutableInstruction21c(
                    Opcode.CONST_STRING,
                    1,
                    ImmutableStringReference(", globalCommandEventDataDecoratorsInternal="),
                ),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 1, 0, 0, 0, sbAppendString),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 12, 0, 0, 0, sbAppendString),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 7, 0, 0, 0, 0, sbToString),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 0),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
            )
        )

        assertTrue(method.containsToStringProperty("horizontalCollectionSwipeProtector="))
        assertTrue(method.containsToStringProperty(", globalCommandEventDataDecoratorsInternal="))
        assertFalse(method.containsToStringProperty("missingProperty="))
        assertEquals(swipeField, method.findFieldFromToString("horizontalCollectionSwipeProtector="))
        assertEquals(decoratorsField, method.findFieldFromToString(", globalCommandEventDataDecoratorsInternal="))
    }

    @Test
    fun `resolves direct field appends without String valueOf`() {
        val method = buildToStringMethod(
            listOf(
                ImmutableInstruction21c(Opcode.CONST_STRING, 1, ImmutableStringReference(", identifierProperty=")),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 1, 0, 0, 0, sbAppendString),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 2, 9, identifierField),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 2, 0, 0, 0, sbAppendString),
                ImmutableInstruction21c(Opcode.CONST_STRING, 1, ImmutableStringReference(", heightConstraint=")),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 1, 0, 0, 0, sbAppendString),
                ImmutableInstruction22c(Opcode.IGET_OBJECT, 3, 9, heightField),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 3, 0, 0, 0, sbAppendObject),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 1),
            )
        )

        assertEquals(identifierField, method.findFieldFromToString(", identifierProperty="))
        assertEquals(heightField, method.findFieldFromToString("heightConstraint="))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `missing property throws IllegalArgumentException`() {
        val method = buildToStringMethod(
            listOf(
                ImmutableInstruction21c(Opcode.CONST_STRING, 1, ImmutableStringReference("other=")),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 1),
            )
        )

        method.findFieldFromToString("absent=")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non-field method result throws IllegalArgumentException instead of NPE`() {
        val method = buildToStringMethod(
            listOf(
                ImmutableInstruction21c(
                    Opcode.CONST_STRING,
                    1,
                    ImmutableStringReference(", globalCommandEventDataDecoratorsInternal="),
                ),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 1, 0, 0, 0, sbAppendString),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 1, 9, 0, 0, 0, 0, getterMethod),
                ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT, 2),
                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 7, 2, 0, 0, 0, sbAppendObject),
                ImmutableInstruction11x(Opcode.RETURN_OBJECT, 2),
            )
        )

        method.findFieldFromToString(", globalCommandEventDataDecoratorsInternal=")
    }
}
