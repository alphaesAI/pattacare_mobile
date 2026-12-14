package com.pattacare.patient.navigation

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
import com.pattacare.patient.ui.common.ComingSoonScreen
import com.pattacare.patient.ui.profile.ConnectionState
import com.pattacare.patient.ui.profile.ProfileContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import com.pattacare.patient.R as AppR

/** Screen tests on the JVM with Robolectric, so they run on every build without a phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a coming soon screen shows its title and text`() {
        compose.setContent {
            PattacareTheme { ComingSoonScreen(AppR.string.tab_readings, AppR.string.readings_coming) }
        }

        compose.onNodeWithText("Readings").assertIsDisplayed()
        compose.onNodeWithText(
            "Your blood pressure, oxygen, pulse and weight readings will appear here.",
        ).assertIsDisplayed()
    }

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
