package com.example

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import com.example.ui.components.PasscodePromptDialog
import com.example.ui.theme.AnoteVoceTheme
import com.example.utils.LockUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class UiFluidityAndDrawerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `passcode prompt displays spinner and ignores duplicate unlock taps while unlocking`() {
        var unlockCount = 0
        var lastPassword = ""
        var isUnlocking by mutableStateOf(false)

        composeRule.setContent {
            AnoteVoceTheme {
                PasscodePromptDialog(
                    noteTitle = "Cofre",
                    hint = "Dica teste",
                    hasError = false,
                    isUnlocking = isUnlocking,
                    onDismiss = {},
                    onUnlock = { password ->
                        unlockCount += 1
                        lastPassword = password
                        isUnlocking = true
                    }
                )
            }
        }

        composeRule.onNodeWithTag("passcode_input").performTextInput("MinhaSenha123")
        composeRule.onNodeWithTag("passcode_unlock_button").performClick()
        composeRule.waitForIdle()

        assertEquals(1, unlockCount)
        assertEquals("MinhaSenha123", lastPassword)
        composeRule.onNodeWithTag("passcode_unlock_spinner").assertIsDisplayed()
        composeRule.onNodeWithTag("passcode_unlock_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("passcode_input").assertIsNotEnabled()

        // Clicking again while in flight must be ignored
        composeRule.onNodeWithTag("passcode_unlock_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, unlockCount)

        // Resetting loading re-enables button and allows IME Done submission
        isUnlocking = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Desbloquear").assertIsDisplayed()
        composeRule.onNodeWithTag("passcode_input").performImeAction()
        composeRule.waitForIdle()
        assertEquals(2, unlockCount)
    }

    @Test
    fun `lock utils iterative sha256 matches naive reference byte for byte`() {
        val salt = "00112233445566778899aabbccddeeff"
        val password = "SenhaTeste-🔑"

        val actualHash = LockUtils.hashPassword(password, salt)

        // Reference computation matching original 20,000-iteration specification
        val saltBytes = salt.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(saltBytes)
        digest.update(password.toByteArray(StandardCharsets.UTF_8))
        var current = digest.digest()
        repeat(19_999) {
            digest.reset()
            current = digest.digest(current)
        }
        val expectedHash = current.joinToString("") { "%02x".format(it) }

        assertEquals(expectedHash, actualHash)
        assertTrue(LockUtils.verifyPassword(password, salt, actualHash))
        assertFalse(LockUtils.verifyPassword("outra", salt, actualHash))
    }
}
