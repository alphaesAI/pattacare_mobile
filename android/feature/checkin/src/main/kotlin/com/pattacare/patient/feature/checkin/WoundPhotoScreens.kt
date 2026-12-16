package com.pattacare.patient.feature.checkin

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.ui.Hero
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun WoundPhotoScreen(question: CheckInStep.WoundPhoto, state: CheckInUiState, actions: CheckInActions) {
    when (state.photoStage) {
        PhotoStage.ASK ->
            if (state.sharing.agreed) AskPhoto(question, state, actions) else AskToAgree(state, actions)

        PhotoStage.CAMERA -> CameraScreen(onTaken = actions.photo.onTaken, onClose = actions.onBack)

        PhotoStage.CHECK -> CheckPhoto(state, actions)

        PhotoStage.NOT_ALLOWED, PhotoStage.FAILED -> NoCamera(state, actions)
    }
}

@Composable
private fun Skip(actions: CheckInActions, text: Int = R.string.checkin_photo_skip) =
    QuietButton(stringResource(text), actions.photo.onSkip)

@Composable
private fun NobodyLooks() = Notice(
    stringResource(R.string.checkin_photo_not_right_away),
    stringResource(R.string.checkin_photo_call),
    PattacareIcons.Alert,
    NoticeTone.Info,
)

/** Before the first photo. Nothing is taken or kept without "I agree". */
@Composable
private fun AskToAgree(state: CheckInUiState, actions: CheckInActions) = StepFrame(
    state,
    stringResource(R.string.checkin_photo_agree_title),
    actions,
    centered = false,
    onNext = actions.photo.onAgree,
    nextText = stringResource(R.string.checkin_photo_agree),
    below = { Skip(actions, R.string.checkin_photo_disagree) },
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Fact(PattacareIcons.Person, R.string.checkin_photo_who_title, R.string.checkin_photo_who)
        Fact(PattacareIcons.Lock, R.string.checkin_photo_where_title, R.string.checkin_photo_where)
        Fact(PattacareIcons.Camera, R.string.checkin_photo_what_title, R.string.checkin_photo_what)
        Fact(PattacareIcons.Trash, R.string.checkin_photo_decide_title, R.string.checkin_photo_decide)
        NobodyLooks()
    }
}

@Composable
private fun Fact(icon: Int, title: Int, text: Int) = Row(
    Modifier.semantics(mergeDescendants = true) {},
    horizontalArrangement = Arrangement.spacedBy(14.dp),
) {
    Icon(painterResource(icon), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val DAY = DateTimeFormatter.ofPattern("d MMMM")

@Composable
private fun AskPhoto(question: CheckInStep.WoundPhoto, state: CheckInUiState, actions: CheckInActions) = StepFrame(
    state,
    question.label,
    actions,
    centered = false,
    onNext = actions.photo.onTake,
    nextText = stringResource(R.string.checkin_photo_take),
    above = { Because() },
    below = { Skip(actions) },
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(20.dp)).background(DrawingInk),
            Alignment.Center,
        ) {
            Canvas(Modifier.size(206.dp, 128.dp)) { drawFrame(4.dp.toPx(), 28.dp.toPx()) }
            Text(
                stringResource(R.string.checkin_photo_frame),
                Modifier.widthIn(max = 170.dp),
                color = Color.White,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
        Tick(R.string.checkin_photo_light)
        Tick(R.string.checkin_photo_steady)
        NobodyLooks()
        state.sharing.agreedAt?.let {
            Text(
                stringResource(R.string.checkin_photo_agreed_on, DAY.format(it.atZone(ZoneId.systemDefault()))),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Because() = Text(
    stringResource(R.string.checkin_photo_because),
    Modifier
        .padding(bottom = 10.dp)
        .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(9.dp))
        .padding(horizontal = 11.dp, vertical = 4.dp),
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.onErrorContainer,
)

@Composable
private fun Tick(text: Int) = Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Icon(
        painterResource(PattacareIcons.CheckCircle),
        null,
        Modifier.size(22.dp),
        tint = MaterialTheme.colorScheme.primary,
    )
    Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
}

/** Four corners, as large as the canvas. */
internal fun DrawScope.drawFrame(line: Float, length: Float) {
    val inset = line / 2
    val (right, bottom) = size.width - inset to size.height - inset
    val corners = Path()
    for ((x, y) in listOf(inset to inset, right to inset, right to bottom, inset to bottom)) {
        corners.moveTo(x, if (y == inset) y + length else y - length)
        corners.lineTo(x, y)
        corners.lineTo(if (x == inset) x + length else x - length, y)
    }
    drawPath(corners, Color.White, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** [description]: null when words beside it already say the same. */
@Composable
internal fun PhotoPicture(photo: TakenPhoto, modifier: Modifier, description: String?) {
    val picture =
        remember(photo) {
            // Half as large is enough for the screen, and needs a quarter of the memory.
            val options = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeByteArray(photo.jpeg, 0, photo.jpeg.size, options)?.asImageBitmap()
        } ?: return
    Image(
        picture,
        description,
        // In the picture's own shape, so nothing of it is cut off.
        if (description == null) modifier else modifier.aspectRatio(picture.width.toFloat() / picture.height),
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun CheckPhoto(state: CheckInUiState, actions: CheckInActions) = StepFrame(
    state,
    stringResource(R.string.checkin_photo_check_title),
    actions,
    centered = false,
    onNext = actions.photo.onUse,
    nextText = stringResource(R.string.checkin_photo_use),
    below = {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
            QuietButton(stringResource(R.string.checkin_photo_again), actions.photo.onTake)
            // For a patient who changes their mind after seeing it.
            Skip(actions)
        }
    },
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        state.photo?.let {
            PhotoPicture(
                it,
                Modifier.align(Alignment.CenterHorizontally).heightIn(max = 380.dp).clip(RoundedCornerShape(20.dp)),
                stringResource(R.string.checkin_photo_yours),
            )
        }
        Tick(R.string.checkin_photo_check_whole)
        Tick(R.string.checkin_photo_check_sharp)
        Tick(R.string.checkin_photo_check_face)
    }
}

@Composable
private fun NoCamera(state: CheckInUiState, actions: CheckInActions) {
    val allowed = state.photoStage == PhotoStage.FAILED
    StepFrame(
        state,
        stringResource(if (allowed) R.string.checkin_camera_failed_title else R.string.checkin_camera_title),
        actions,
        centered = false,
        onNext = if (allowed) actions.photo.onTake else actions.photo.onPhoneSettings,
        nextText =
        stringResource(if (allowed) R.string.checkin_try_again else R.string.checkin_camera_settings),
        below = { Skip(actions) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (allowed) {
                Text(stringResource(R.string.checkin_camera_failed), style = MaterialTheme.typography.bodyLarge)
            } else {
                Notice(
                    stringResource(R.string.checkin_camera_allow_title),
                    stringResource(R.string.checkin_camera_allow),
                    PattacareIcons.Camera,
                    NoticeTone.Info,
                )
            }
            Text(
                stringResource(R.string.checkin_camera_without),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- after the answers were received

@Composable
internal fun SendingPhotoScreen(state: CheckInUiState, actions: CheckInActions) = Column(Modifier.fillMaxSize()) {
    FillingScroll(Modifier.weight(1f)) {
        Hero(
            stringResource(R.string.checkin_photo_answers_received),
            stringResource(R.string.checkin_photo_being_sent),
            logo = false,
        )
        Column(
            Modifier.fillMaxWidth().padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val percent = (state.photoProgress * 100).toInt()
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    { state.photoProgress },
                    Modifier.size(140.dp),
                    strokeWidth = 14.dp,
                    trackColor = MaterialTheme.colorScheme.outlineVariant,
                    gapSize = 0.dp,
                )
                // The circle says the same to a screen reader.
                Text(
                    stringResource(R.string.checkin_photo_percent, percent),
                    Modifier.clearAndSetSemantics {},
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            StepTitle(stringResource(R.string.checkin_photo_sending))
            SmallText(stringResource(R.string.checkin_photo_keep_open))
        }
        Box(Modifier)
    }
    BottomButtons { QuietButton(stringResource(R.string.checkin_photo_stop), actions.photo.onStop) }
}

@Composable
internal fun PhotoNotSentScreen(page: CheckInPage.PhotoNotSent, actions: CheckInActions) =
    Column(Modifier.fillMaxSize()) {
        val refused = page.refused
        FillingScroll(Modifier.weight(1f), Arrangement.Top) {
            Hero(
                stringResource(R.string.checkin_photo_answers_received),
                stringResource(R.string.checkin_photo_only_missing),
                logo = false,
            )
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Notice(
                    stringResource(R.string.checkin_photo_not_sent),
                    when {
                        refused == null -> stringResource(R.string.checkin_photo_not_sent_body)
                        else -> refused.ifBlank { stringResource(R.string.checkin_photo_refused) }
                    },
                    PattacareIcons.Alert,
                    NoticeTone.Problem,
                )
                SmallText(stringResource(R.string.checkin_photo_call))
            }
        }
        BottomButtons {
            if (refused == null) {
                PrimaryButton(stringResource(R.string.checkin_try_again), actions.photo.onSend)
                QuietButton(stringResource(R.string.checkin_photo_go_on), actions.photo.onGoOnWithout)
            } else {
                PrimaryButton(stringResource(R.string.checkin_photo_go_on), actions.photo.onGoOnWithout)
            }
        }
    }
