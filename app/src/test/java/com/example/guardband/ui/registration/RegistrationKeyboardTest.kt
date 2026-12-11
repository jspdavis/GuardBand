package com.example.guardband.ui.registration

import android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
import android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
import android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
import android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_UNSPECIFIED
import android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Sign-up's screens let the keyboard cover them: whatever adjustment a
 * window had, it becomes "nothing", and the state the manifest chose stays.
 */
class RegistrationKeyboardTest {

    private fun adjustOf(mode: Int) = mode and SOFT_INPUT_MASK_ADJUST

    @Test
    fun `resize, pan and unspecified all become adjust nothing`() {
        for (adjust in listOf(SOFT_INPUT_ADJUST_RESIZE, SOFT_INPUT_ADJUST_PAN, SOFT_INPUT_ADJUST_UNSPECIFIED)) {
            assertEquals(SOFT_INPUT_ADJUST_NOTHING, adjustOf(RegistrationActivity.softInputModeHoldingLayout(adjust)))
        }
    }

    @Test
    fun `the keyboard's starting state is kept`() {
        val mode = RegistrationActivity.softInputModeHoldingLayout(SOFT_INPUT_STATE_HIDDEN or SOFT_INPUT_ADJUST_RESIZE)
        assertEquals(SOFT_INPUT_STATE_HIDDEN or SOFT_INPUT_ADJUST_NOTHING, mode)

        val always = RegistrationActivity.softInputModeHoldingLayout(SOFT_INPUT_STATE_ALWAYS_HIDDEN or SOFT_INPUT_ADJUST_PAN)
        assertEquals(SOFT_INPUT_STATE_ALWAYS_HIDDEN or SOFT_INPUT_ADJUST_NOTHING, always)
    }

    @Test
    fun `an unspecified window gets only the adjustment`() {
        assertEquals(
            SOFT_INPUT_STATE_UNSPECIFIED or SOFT_INPUT_ADJUST_NOTHING,
            RegistrationActivity.softInputModeHoldingLayout(0)
        )
    }

    @Test
    fun `applying it twice changes nothing more`() {
        val once = RegistrationActivity.softInputModeHoldingLayout(SOFT_INPUT_STATE_HIDDEN or SOFT_INPUT_ADJUST_RESIZE)
        assertEquals(once, RegistrationActivity.softInputModeHoldingLayout(once))
    }
}
