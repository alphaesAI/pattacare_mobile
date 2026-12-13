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
@Config(sdk = [36])
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a coming soon screen shows its title and text`() {
        compose.setContent {
            PattacareTheme { ComingSoonScreen(AppR.string.tab_medicines, AppR.string.medicines_coming) }
        }

        compose.onNodeWithText("Medicines").assertIsDisplayed()
        compose.onNodeWithText("Your medicines and reminders will appear here.").assertIsDisplayed()
    }

    @Test
    fun `offline shows a message and a try again button that works`() {
        var retries = 0
        compose.setContent {
            PattacareTheme { ProfileContent(ConnectionState.Known(ServerStatus.Offline), onRetry = { retries++ }) }
        }

        compose.onNodeWithText("Not connected. Check your internet connection.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun `online shows the server version and no button`() {
        compose.setContent {
            PattacareTheme { ProfileContent(ConnectionState.Known(ServerStatus.Online("0.1.0")), onRetry = {}) }
        }

        compose.onNodeWithText("Connected to Pattacare (version 0.1.0)").assertIsDisplayed()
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
}
