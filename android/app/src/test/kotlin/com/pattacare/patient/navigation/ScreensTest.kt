package com.pattacare.patient.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.Patient
import com.pattacare.patient.core.model.ServerStatus
import com.pattacare.patient.ui.profile.ConnectionState
import com.pattacare.patient.ui.profile.ProfileContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Screen tests on the JVM with Robolectric, so they run on every build without a phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `offline shows a message and a try again button that works`() {
        var retries = 0
        compose.setContent {
            PattacareTheme {
                ProfileContent(null, ConnectionState.Known(ServerStatus.Offline), onRetry = {
                    retries++
                }, onSignOut = {})
            }
        }

        compose.onNodeWithText("Not connected").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `online shows the server version and no button`() {
        compose.setContent {
            PattacareTheme {
                ProfileContent(null, ConnectionState.Known(ServerStatus.Online("0.1.0")), onRetry = {}, onSignOut = {})
            }
        }

        compose.onNodeWithText("Connected (0.1.0)").assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("Try again").fetchSemanticsNodes().size)
    }

    @Test
    fun `the bottom bar has five tabs and moves between them`() {
        compose.setContent { PattacareTheme { BottomBarOnly() } }

        compose.onAllNodes(isSelectable()).assertCountEquals(5)
        for (tab in listOf("Medicines", "Readings", "Check-in", "Profile", "Today")) {
            // The tab button, not the screen title that has the same words.
            val button = compose.onNode(hasText(tab) and isSelectable())
            button.performClick()
            button.assertIsSelected()
        }
    }

    @Test
    fun `the buttons on Today open the other tabs, and their action starts only once`() {
        val started = mutableListOf<String>()

        @Composable
        fun tab(name: String, frame: TabFrame) {
            Text("$name ${frame.startNow}")
            LaunchedEffect(frame.startNow) {
                if (frame.startNow) {
                    started += name
                    frame.onStarted()
                }
            }
        }
        compose.setContent {
            PattacareTheme {
                PattacareApp(
                    today = { medicines, checkIn, reading ->
                        Column {
                            Button(medicines) { Text("to medicines") }
                            Button(checkIn) { Text("to check-in") }
                            Button(reading) { Text("to reading") }
                        }
                    },
                    profile = {},
                    medicines = { Text("the medicines") },
                    readings = { tab("readings", it) },
                    checkIn = { tab("checkin", it) },
                )
            }
        }
        val today = compose.onNode(hasText("Today") and isSelectable())
        compose.onNodeWithText("to check-in").performClick()
        compose.onNode(hasText("Check-in") and isSelectable()).assertIsSelected()
        today.performClick()
        compose.onNodeWithText("to reading").performClick()
        compose.onNode(hasText("Readings") and isSelectable()).assertIsSelected()
        assertEquals(listOf("checkin", "readings"), started)

        today.performClick()
        compose.onNode(hasText("Readings") and isSelectable()).performClick()
        compose.onNodeWithText("readings false").assertIsDisplayed()
        today.performClick()
        compose.onNode(hasText("Check-in") and isSelectable()).performClick()
        compose.onNodeWithText("checkin false").assertIsDisplayed()
        today.performClick()
        compose.onNodeWithText("to medicines").performClick()
        compose.onNodeWithText("the medicines").assertIsDisplayed()
        assertEquals(2, started.size)
    }

    private fun askSignOut(unsent: Boolean) {
        compose.setContent {
            PattacareTheme {
                ProfileContent(null, ConnectionState.Checking, onRetry = {}, onSignOut = {}, unsent = unsent)
            }
        }
        compose.onNodeWithText("Sign out").performClick()
    }

    @Test
    fun `sign out warns when something is not sent yet`() {
        askSignOut(unsent = true)

        compose.onNodeWithText("Some readings or answers are not sent yet").assertIsDisplayed()
        compose.onNodeWithText("They will be lost if you sign out now.").assertIsDisplayed()
    }

    @Test
    fun `sign out does not warn when everything was sent`() {
        askSignOut(unsent = false)

        compose.onNodeWithText("Sign out of Pattacare?").assertIsDisplayed()
        compose.onAllNodesWithText("not sent yet", substring = true).assertCountEquals(0)
    }

    @Test
    fun `the profile shows the patient, and sign out asks first`() {
        var signedOut = 0
        compose.setContent {
            PattacareTheme {
                ProfileContent(
                    Patient("p1", "Test Patient", "TEST-0001"),
                    ConnectionState.Known(ServerStatus.Online("0.1.0")),
                    onRetry = {},
                    onSignOut = { signedOut++ },
                )
            }
        }

        compose.onNodeWithText("Test Patient").assertIsDisplayed()
        compose.onNodeWithText("Hospital number TEST-0001").assertIsDisplayed()
        compose.onNodeWithText("Sign out").performClick()
        compose.onNodeWithText("Sign out of Pattacare?").assertIsDisplayed()
        assertEquals(0, signedOut)

        compose.onNodeWithText("Stay signed in").performClick()
        assertEquals(0, compose.onAllNodesWithText("Sign out of Pattacare?").fetchSemanticsNodes().size)

        compose.onNodeWithText("Sign out").performClick()
        compose.onAllNodesWithText("Sign out")[1].performClick()
        assertEquals(1, signedOut)
    }
}
