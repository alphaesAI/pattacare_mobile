package com.pattacare.patient.feature.signin

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.SignInProblem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A button, not a heading or text with the same words. */
private fun hasClickActionButton() = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

@RunWith(AndroidJUnit4::class)
// A normal phone screen; Robolectric's default (320 x 470 dp) is smaller than any phone in use.
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun signIn(
        state: SignInUiState,
        expired: Boolean = false,
        now: Long = 0,
        onSignIn: () -> Unit = {},
        number: TextFieldState = TextFieldState(),
        password: TextFieldState = TextFieldState(),
    ) = compose.setContent {
        PattacareTheme {
            SignInScreen(
                state = state,
                expired = expired,
                hospitalPhone = null,
                now = { now },
                onBack = {},
                number = number,
                password = password,
                onChangeNumber = {},
                onSignIn = onSignIn,
                onForgot = {},
                onPauseEnded = {},
            )
        }
    }

    @Test
    fun `welcome offers sign in and setup, and hides the call button without a number`() {
        var setUp = 0
        compose.setContent {
            PattacareTheme { WelcomeScreen(onSignIn = {}, onSetUp = { setUp++ }, hospitalPhone = null) }
        }

        compose.onNodeWithText("Sign in").assertIsDisplayed()
        compose.onNodeWithText("First time here? Set up the app").performClick()
        assertEquals(1, setUp)
        assertEquals(0, compose.onAllNodes(hasContentDescription("Call the hospital")).fetchSemanticsNodes().size)
    }

    @Test
    fun `welcome shows the call button when the hospital number is set`() {
        compose.setContent { PattacareTheme { WelcomeScreen({}, {}, hospitalPhone = "+910000000000") } }

        compose.onNodeWithText(" Call the hospital").assertIsDisplayed()
    }

    @Test
    fun `sign in shows the remembered number and the button waits for a password`() {
        signIn(SignInUiState(rememberedNumber = "TEST-0001"))

        compose.onNodeWithText("TEST-0001").assertIsDisplayed()
        compose.onNodeWithText("Change").assertIsDisplayed()
        compose.onNode(hasText("Sign in") and hasClickActionButton()).assertIsNotEnabled()
    }

    @Test
    fun `typing fills the field the screen logic reads`() {
        val password = TextFieldState()
        signIn(SignInUiState(rememberedNumber = "TEST-0001"), password = password)

        compose.onNode(hasSetTextAction() and hasText("Password")).performTextInput("abc")

        assertEquals("abc", password.text.toString())
    }

    @Test
    fun `the hospital number keeps its capital and small letters while typing, without losing any`() {
        val number = TextFieldState()
        signIn(SignInUiState(), number = number)

        compose.onNode(hasSetTextAction() and hasText("Hospital number")).performTextInput("ABc_02 x")

        assertEquals("ABc_02x", number.text.toString())
        compose.onNodeWithText("Type it exactly as on your papers, with the same capital and small letters.")
            .assertIsDisplayed()
    }

    @Test
    fun `a wrong password is explained under the field`() {
        signIn(SignInUiState(rememberedNumber = "TEST-0001", problem = SignInProblem.WrongDetails))

        compose.onNodeWithText(
            "The hospital number or password is not correct. Check them and try again.",
        ).assertIsDisplayed()
    }

    @Test
    fun `no internet shows a message box`() {
        signIn(
            SignInUiState(rememberedNumber = "TEST-0001", problem = SignInProblem.NoInternet),
            password = TextFieldState("x"),
        )

        compose.onNodeWithText("No internet connection").assertIsDisplayed()
        compose.onNode(hasText("Try again") and hasClickActionButton()).assertIsEnabled()
    }

    @Test
    fun `a session that ended is explained calmly`() {
        signIn(SignInUiState(rememberedNumber = "TEST-0001"), expired = true)

        compose.onNodeWithText("Please sign in again").assertIsDisplayed()
    }

    @Test
    fun `while signing in the button says so`() {
        signIn(SignInUiState(rememberedNumber = "TEST-0001", working = true), password = TextFieldState("x"))

        compose.onNodeWithText("Signing in…").assertIsDisplayed()
    }

    @Test
    fun `a pause shows the time left, read out in words`() {
        signIn(SignInUiState(pausedUntil = 872_000), now = 0)

        compose.onNodeWithText("Signing in is paused").assertIsDisplayed()
        compose.onNodeWithText("14:32").assertIsDisplayed()
        compose.onNodeWithContentDescription("14 minutes and 32 seconds").assertIsDisplayed()
    }

    @Test
    fun `the pause reads one minute in the singular`() {
        signIn(SignInUiState(pausedUntil = 61_000), now = 0)

        compose.onNodeWithContentDescription("1 minute and 1 second").assertIsDisplayed()
    }

    @Composable
    private fun TestSetup(
        state: SetupUiState,
        number: String = "",
        code: String = "",
        password: String = "",
        codeState: TextFieldState = TextFieldState(code),
    ) = SetupScreen(
        state = state,
        onBack = {},
        number = TextFieldState(number),
        code = codeState,
        password = TextFieldState(password),
        onPaste = {},
        onNext = {},
        onFinish = {},
    )

    @Test
    fun `typing a code cleans it and shows it with a dash`() {
        val code = TextFieldState()
        compose.setContent { PattacareTheme { TestSetup(SetupUiState(), codeState = code) } }

        compose.onNode(hasSetTextAction() and hasText("Code from the hospital")).performTextInput("k7qm 3hxp")

        assertEquals("K7QM3HXP", code.text.toString())
        compose.onNodeWithText("K7QM-3HXP").assertIsDisplayed()
    }

    @Test
    fun `setup step 1 shows the code with a dash and waits for both fields`() {
        compose.setContent {
            PattacareTheme {
                TestSetup(SetupUiState(), number = "TEST-0001", code = "K7QM3H")
            }
        }

        compose.onNodeWithText("Step 1 of 2").assertIsDisplayed()
        compose.onNodeWithText("K7QM-3H").assertIsDisplayed()
        compose.onNode(hasText("Next") and hasClickActionButton()).assertIsNotEnabled()
    }

    @Test
    fun `setup step 2 ticks the password rule`() {
        compose.setContent {
            PattacareTheme {
                TestSetup(SetupUiState(step = 2), number = "TEST-0001", code = "K7QM3HXP", password = "sunrise26")
            }
        }

        compose.onNodeWithText("Choose a password").assertIsDisplayed()
        compose.onNodeWithText("At least 8 characters").assertIsDisplayed()
        compose.onNode(hasText("Finish setup") and hasClickActionButton()).assertIsEnabled()
    }

    @Test
    fun `setup done greets the patient by first name`() {
        var opened = 0
        compose.setContent {
            PattacareTheme { SetupDoneScreen(Patient("p1", "Test Patient", null), onOpen = { opened++ }) }
        }

        compose.onNodeWithText("You're all set, Test").assertIsDisplayed()
        compose.onNodeWithText("Open Pattacare").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `sign-in screens block screenshots, and the block ends when they close`() {
        var show by mutableStateOf(true)
        compose.setContent { if (show) SecureWindow() }
        val flags = { compose.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE }

        compose.waitForIdle()
        assertTrue(flags() != 0)
        show = false
        compose.waitForIdle()
        assertEquals(0, flags())
    }

    @Test
    fun `when something is not sent yet, the patient is told, without saying what`() {
        signIn(SignInUiState(rememberedNumber = "TEST-0001", unsent = true), expired = true)

        compose.onNodeWithText("Some answers are not sent yet. Sign in to send them.").assertIsDisplayed()
    }
}
