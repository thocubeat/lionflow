package no.lionflow.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** What is touched on the drum is what is chosen, wherever on the row the finger lands. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h800dp-420dpi")
class ReelTest {
    @get:Rule val compose = createComposeRule()

    @Test fun theRowUnderTheFingerIsChosen() {
        val opened = mutableListOf<Int>()
        val ended = mutableListOf<Int>()
        compose.setContent {
            Reel((0..7).toList(), { it }, { opened += it }, "Delete", { ended += it }, Modifier.width(380.dp).testTag("drum")) { _, _ -> Box(Modifier.fillMaxSize()) }
        }
        // It starts on the first one.
        for (y in listOf(-20, 0, 20, 48)) {
            compose.onNodeWithTag("drum").performTouchInput { click(Offset(width / 3f, height / 2f + y * density)) }
            compose.waitForIdle()
        }
        assertEquals(listOf(0, 0, 0, 1), opened)

        // Rolled one row on: one above it and the rest below.
        compose.onNodeWithTag("drum").performTouchInput { swipeUp(startY = height / 2f, endY = height / 2f - 66 * density, durationMillis = 1200) }
        compose.waitForIdle()
        val got = mutableListOf<Pair<Int, Int>>()
        for (y in listOf(-60, -48, -20, -10, 0, 10, 20, 48, 60)) {
            opened.clear()
            compose.onNodeWithTag("drum").performTouchInput { click(Offset(width / 3f, height / 2f + y * density)) }
            compose.waitForIdle()
            got += y to (opened.singleOrNull() ?: -1)
        }
        assertEquals(listOf(-60 to 0, -48 to 0, -20 to 1, -10 to 1, 0 to 1, 10 to 1, 20 to 1, 48 to 2, 60 to 2), got)

        // Rolled right up, as when the first one is chosen: every part of its row is its own.
        compose.onNodeWithTag("drum").performTouchInput { swipeDown(startY = height / 2f, endY = height * 0.98f, durationMillis = 400) }
        compose.waitForIdle()
        opened.clear()
        for (y in listOf(-20, 0, 12, 20, 48)) {
            compose.onNodeWithTag("drum").performTouchInput { click(Offset(width / 3f, height / 2f + y * density)) }
            compose.waitForIdle()
        }
        assertEquals(listOf(0, 0, 0, 0, 1), opened)
        assertEquals(emptyList<Int>(), ended)

        // The symbol at the end takes away the one in the middle, and nothing else.
        opened.clear()
        for (y in listOf(-15, 15)) compose.onNodeWithTag("drum").performTouchInput { click(Offset(width - 26 * density, height / 2f + y * density)) }
        compose.waitForIdle()
        assertEquals(listOf(0, 0), ended)
        assertEquals(emptyList<Int>(), opened)
    }
}
