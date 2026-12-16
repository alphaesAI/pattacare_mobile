package com.pattacare.patient.feature.checkin

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.data.checkin.PhotoSharing
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.BodyPlaces
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pain map, the wound photo, and what is sent of the picture. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PictureScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val nexts = mutableListOf<CheckInAnswer?>()
    private val done = mutableListOf<String>()

    private fun state(page: CheckInPage, vararg more: Pair<String, CheckInAnswer>) = CheckInUiState(
        today = CheckInToday.Done(6),
        page = page,
        allSteps = PICTURE_STEPS,
        answers = mapOf("PAIN" to CheckInAnswer.Pain(4), "WOUND" to CheckInAnswer.YesNo(true), *more),
        firstName = "Asha",
        sharing = PhotoSharing(NOW),
        zone = KOLKATA,
    )

    private fun show(state: CheckInUiState) = compose.setContent {
        PattacareTheme {
            CheckInContent(
                state,
                CheckInActions(
                    onNext = { nexts += it },
                    onBack = { done += "back" },
                    onFinish = { done += "finish" },
                    photo =
                    PhotoActions(
                        onAgree = { done += "agree" },
                        onTake = { done += "take" },
                        onUse = { done += "use" },
                        onSkip = { done += "skip" },
                        onPhoneSettings = { done += "settings" },
                        onSend = { done += "send" },
                        onStop = { done += "stop" },
                        onGoOnWithout = { done += "without" },
                    ),
                ),
            )
        }
    }

    private fun step(step: CheckInStep, vararg more: Pair<String, CheckInAnswer>) =
        state(CheckInPage.Step(PICTURE_STEPS.indexOf(step)), *more)

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun press(text: String) = compose.onNodeWithText(text).performClick()

    private fun place(code: String) = compose.onNode(hasContentDescription("Place $code") and isToggleable())

    private fun photo(width: Int = 40, height: Int = 30): ByteArray =
        photoToSend(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888), Rect(0, 0, width, height), 0)

    @Test
    fun `places on the belly and the body go together`() {
        show(step(PLACES))

        compose.onNodeWithText("Where does it hurt?").assertIsDisplayed()
        place("belly_navel").assertIsOff().performClick().assertIsOn()
        place("belly_upper_left").performClick()
        tap("It hurts somewhere else")
        compose.onNodeWithText("Belly: 2 places").assertIsDisplayed()
        place("shoulder_right").performClick()
        press("Back")
        place("back_lower").performClick()
        // The shoulder is the same one from behind.
        place("shoulder_right").assertIsOn()
        compose.onNodeWithContentDescription("Remove: Place shoulder_right").performScrollTo().performClick()
        press("Next")

        val places = nexts.single() as CheckInAnswer.Places
        assertEquals(setOf("belly_navel", "belly_upper_left", "back_lower"), places.codes.toSet())
    }

    @Test
    fun `chosen places survive when Android starts the screen again`() {
        val again = StateRestorationTester(compose)
        again.setContent {
            PattacareTheme { CheckInContent(step(PLACES), CheckInActions(onNext = { nexts += it })) }
        }
        place("belly_navel").performClick()
        again.emulateSavedInstanceStateRestore()
        place("belly_navel").assertIsOn()
        press("Next")
        assertEquals(CheckInAnswer.Places(listOf("belly_navel")), nexts.single())
    }

    @Test
    fun `left and right change sides from behind`() {
        show(step(PLACES))
        tap("It hurts somewhere else")
        fun x(code: String) = place(code).fetchSemanticsNode().boundsInRoot.left

        assertTrue(x("arm_right") < x("arm_left"))
        press("Back")
        assertTrue(x("arm_right") > x("arm_left"))
        assertTrue(x("leg_right") > x("leg_left"))
        assertTrue(x("shoulder_right") > x("shoulder_left"))
    }

    @Test
    fun `all places are in the list, also the ones from the picture`() {
        show(step(PLACES, "PLACES" to CheckInAnswer.Places(listOf("head"))))
        tap("It hurts somewhere else")
        press("Choose from a list")

        for (code in BodyPlaces.ALL) {
            compose.onNode(hasText("Place $code") and isToggleable()).performScrollTo().assertHeightIsAtLeast(48.dp)
        }
        compose.onNode(hasText("Place head") and isToggleable()).performScrollTo().assertIsOn()
        compose.onNode(hasText("Place leg_left") and isToggleable()).performScrollTo().performClick()
        // Back goes to the body, then to the belly, and only then to the question before.
        repeat(2) { compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
        compose.onNodeWithText("It hurts somewhere else").assertExists()
        assertTrue(done.isEmpty())
        press("Next")
        assertEquals(CheckInAnswer.Places(listOf("head", "leg_left")), nexts.single())
    }

    @Test
    fun `not sure and places exclude each other`() {
        show(step(PLACES))
        place("belly_navel").performClick()
        tap("I'm not sure")
        place("belly_navel").assertIsOff()
        press("Next")
        place("belly_navel").performClick()
        press("Next")
        place("belly_navel").performClick()
        press("Next")

        assertEquals(
            listOf(
                CheckInAnswer.NotSure,
                CheckInAnswer.Places(listOf("belly_navel")),
                // The view model asks for an answer.
                CheckInAnswer.Places(emptyList()),
            ),
            nexts,
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp", fontScale = 1.6f)
    fun `on a small phone with large text the places are still large enough`() {
        show(step(PLACES))
        for (code in BodyPlaces.BELLY) place(code).performScrollTo().assertHeightIsAtLeast(48.dp)
        place("belly_navel").performClick()
        tap("It hurts somewhere else")
        place("arm_left").performScrollTo().assertWidthIsAtLeast(40.dp)
        compose.onNodeWithText("Belly: 1 place").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Choose from a list").assertIsDisplayed()
    }

    @Test
    fun `before the first photo it says who sees it and asks`() {
        show(step(PHOTO).copy(sharing = PhotoSharing()))

        compose.onNodeWithText("Share a photo of your wound?").assertIsDisplayed()
        compose.onNodeWithText("Only your care team at the hospital.").assertExists()
        compose.onAllNodesWithText("Take photo").assertCountEquals(0)
        press("I agree")
        press("No, skip the photo")
        assertEquals(listOf("agree", "skip"), done)
    }

    @Test
    fun `asking for the photo`() {
        show(step(PHOTO))

        compose.onNodeWithText("Asked because of your wound problem").assertIsDisplayed()
        compose.onNodeWithText("Nobody looks at it right away").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("15 December", substring = true).performScrollTo().assertIsDisplayed()
        press("Take photo")
        press("Skip the photo")
        assertEquals(listOf("take", "skip"), done)
    }

    @Test
    fun `the photo is shown before it is used`() {
        show(step(PHOTO).copy(photoStage = PhotoStage.CHECK, photo = TakenPhoto(photo(400, 300), isNew = true)))

        // In its own shape, 4 to 3, as wide as the screen allows.
        val shown = compose.onNodeWithContentDescription("Your photo").assertIsDisplayed().fetchSemanticsNode().size
        assertEquals(4f / 3, shown.width.toFloat() / shown.height, 0.01f)
        compose.onNodeWithContentDescription("Your photo").assertWidthIsAtLeast(340.dp)
        for (text in listOf("Use this photo", "Take it again", "Skip the photo")) press(text)
        assertEquals(listOf("use", "take", "skip"), done)
    }

    @Test
    fun `no permission for the camera`() {
        show(step(PHOTO).copy(photoStage = PhotoStage.NOT_ALLOWED))
        compose.onNodeWithText("The app cannot use the camera").assertIsDisplayed()
        press("Open phone settings")
        press("Skip the photo")
        assertEquals(listOf("settings", "skip"), done)
    }

    @Test
    fun `a camera that does not work`() {
        show(step(PHOTO).copy(photoStage = PhotoStage.FAILED))
        compose.onNodeWithText("The photo did not work").assertIsDisplayed()
        press("Try again")
        assertEquals(listOf("take"), done)
    }

    @Test
    fun `the camera's buttons`() {
        val pressed = mutableListOf<String>()
        compose.setContent {
            PattacareTheme {
                CameraFrame(
                    light = false,
                    hasLight = true,
                    busy = false,
                    onLight = { pressed += "light $it" },
                    onClose = { pressed += "close" },
                    onShutter = { pressed += "photo" },
                ) { Text("preview") }
            }
        }
        compose.onNodeWithContentDescription("Light").assertIsOff().performClick()
        compose.onNodeWithContentDescription("Take the photo").performClick()
        compose.onNodeWithContentDescription("Close the camera").performClick()
        compose.onNodeWithText("Place the wound inside the frame").assertIsDisplayed()
        assertEquals(listOf("light true", "photo", "close"), pressed)
    }

    @Test
    fun `the list shows the places and the photo`() {
        show(
            state(
                CheckInPage.Review,
                "PLACES" to CheckInAnswer.Places(listOf("head", "belly_navel")),
                "PHOTO" to CheckInAnswer.Photo(taken = true),
            ).copy(photo = TakenPhoto(photo(), isNew = false)),
        )
        compose.onNodeWithText("Place belly_navel, Place head").assertIsDisplayed()
        compose.onNodeWithText("1 photo").assertIsDisplayed()
    }

    @Test
    fun `while the photo is sent, the answers are already safe`() {
        show(state(CheckInPage.SendingPhoto("Received.")).copy(photoProgress = 0.6f))
        compose.onNodeWithText("Your answers were received").assertIsDisplayed()
        compose.onNodeWithText("Please keep the app open.").assertIsDisplayed()
        press("Stop sending the photo")
        assertEquals(listOf("stop"), done)
    }

    @Test
    fun `a photo that did not go`() {
        show(state(CheckInPage.PhotoNotSent("Received.")))
        compose.onNodeWithText("Only the photo is missing.").assertIsDisplayed()
        press("Try again")
        press("Go on without the photo")
        assertEquals(listOf("send", "without"), done)
    }

    @Test
    fun `a photo that can never be used is not tried again`() {
        show(state(CheckInPage.PhotoNotSent("Received.", refused = "The photo is too large.")))
        compose.onNodeWithText("The photo is too large.").assertIsDisplayed()
        compose.onAllNodesWithText("Try again").assertCountEquals(0)
        press("Go on without the photo")
        assertEquals(listOf("without"), done)
    }

    @Test
    fun `the end says that nobody looks at the photo right away`() {
        show(state(CheckInPage.Received("Received.", photo = true)))
        compose.onNodeWithText("Your answers and your photo were received.").assertIsDisplayed()
        compose.onNodeWithText("Nobody looks at your photo right away").assertIsDisplayed()
    }

    @Test
    fun `a photo that waits is offered on the start of the tab`() {
        show(state(CheckInPage.Home).copy(today = CheckInToday.Done(6, photoWaiting = true)))
        compose.onNodeWithText("Your wound photo was not sent").assertIsDisplayed()
        press("Send the photo")
        assertEquals(listOf("send"), done)
    }

    // ------------------------------------------------------------ the picture itself

    @Test
    fun `the photo is turned, cut to what was visible, and made smaller`() {
        val large = Bitmap.createBitmap(4000, 3000, Bitmap.Config.ARGB_8888)
        large.eraseColor(Color.BLUE)
        // The visible part: red at its left edge.
        for (x in 500 until 700) for (y in 500 until 2500 step 1) large.setPixel(x, y, Color.RED)

        val jpeg = photoToSend(large, Rect(500, 500, 3500, 2500), 90)

        val sent = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertEquals(1067 to 1600, sent.width to sent.height)
        // Turned to the right: the left edge is now at the top.
        val top = sent.getPixel(500, 20)
        assertTrue(Color.red(top) > 200 && Color.blue(top) < 60)
        assertTrue(Color.blue(sent.getPixel(500, 1500)) > 200)
        assertFalse("Exif" in jpeg.toString(Charsets.ISO_8859_1))
    }

    @Test
    fun `a small photo is not made larger, and a strange visible part is ignored`() {
        val jpeg = photoToSend(Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888), Rect(90, 90, 99, 99), 0)
        val sent = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        assertEquals(40 to 30, sent.width to sent.height)
    }
}
