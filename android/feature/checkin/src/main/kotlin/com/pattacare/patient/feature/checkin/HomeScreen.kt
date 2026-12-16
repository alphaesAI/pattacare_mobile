package com.pattacare.patient.feature.checkin

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pattacare.patient.core.data.checkin.CheckInToday
import com.pattacare.patient.core.designsystem.PattacareLogo
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.theme.Paper
import com.pattacare.patient.core.designsystem.theme.PattacareTeal
import com.pattacare.patient.core.ui.Hero
import com.pattacare.patient.core.ui.greeting

@Composable
internal fun CheckInContent(state: CheckInUiState, actions: CheckInActions, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        when (val page = state.page) {
            CheckInPage.Home -> HomeScreen(state, actions)

            is CheckInPage.Step -> {
                BackHandler(onBack = actions.onBack)
                AnimatedContent(
                    page.index,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "question",
                ) { index ->
                    // While it fades out, the old question cannot be tapped any more: a fast second
                    // tap must never answer the next question.
                    val current = index == page.index
                    StepScreen(state.copy(page = page.copy(index = index)), if (current) actions else CheckInActions())
                }
            }

            is CheckInPage.SendingPhoto -> {
                BackHandler(onBack = actions.photo.onStop)
                SendingPhotoScreen(state, actions)
            }

            is CheckInPage.PhotoNotSent -> {
                BackHandler(onBack = actions.onFinish)
                PhotoNotSentScreen(page, actions)
            }

            CheckInPage.Review -> {
                BackHandler(onBack = actions.onBack)
                ReviewScreen(state, actions)
            }

            is CheckInPage.Received -> {
                BackHandler(onBack = actions.onFinish)
                ReceivedScreen(state, page, actions)
            }
        }
    }
}

/**
 * A page that scrolls when the text is large, and otherwise fills the screen. The free space goes
 * between the parts. Never use `weight` inside: it would cut off what does not fit.
 */
@Composable
internal fun FillingScroll(
    modifier: Modifier = Modifier,
    arrangement: Arrangement.Vertical = Arrangement.SpaceBetween,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val height = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height),
            verticalArrangement = arrangement,
            content = content,
        )
    }
}

@Composable
private fun HomeScreen(state: CheckInUiState, actions: CheckInActions) {
    val today = state.today
    if (today == null) {
        val loading = stringResource(R.string.checkin_loading)
        Box(Modifier.fillMaxSize().semantics { contentDescription = loading }, Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    FillingScroll {
        Column {
            if (today is CheckInToday.Done) {
                Hero(stringResource(R.string.checkin_done_title), stringResource(R.string.checkin_done_body))
            } else {
                Hero(greeting(state.time, state.firstName), subtitle(today))
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                when (today) {
                    is CheckInToday.Ready ->
                        if (hasRoad(today.checkIn.surgeryDay)) {
                            RecoveryRoad(today.checkIn.surgeryDay!!, done = false)
                        } else {
                            Notice(
                                stringResource(R.string.checkin_how_title),
                                stringResource(R.string.checkin_how_body),
                                PattacareIcons.CheckCircle,
                                NoticeTone.Info,
                            )
                        }

                    is CheckInToday.Done -> {
                        if (state.alreadyReceived) {
                            Notice(
                                stringResource(R.string.checkin_already_title),
                                stringResource(R.string.checkin_already_body),
                                PattacareIcons.Alert,
                                NoticeTone.Warning,
                            )
                        }
                        if (today.photoWaiting) {
                            Notice(
                                stringResource(R.string.checkin_photo_waiting_title),
                                stringResource(R.string.checkin_photo_waiting_body),
                                PattacareIcons.Camera,
                                NoticeTone.Warning,
                            )
                        }
                        if (hasRoad(today.surgeryDay)) RecoveryRoad(today.surgeryDay!!, done = true)
                    }

                    is CheckInToday.CannotShow ->
                        Notice(
                            stringResource(R.string.checkin_cannot_call),
                            stringResource(R.string.checkin_cannot_body),
                            PattacareIcons.Phone,
                            NoticeTone.Problem,
                        )

                    CheckInToday.NoInternet ->
                        Notice(
                            stringResource(R.string.checkin_no_internet),
                            stringResource(R.string.checkin_no_internet_body),
                            PattacareIcons.WifiOff,
                            NoticeTone.Info,
                        )

                    is CheckInToday.ServiceProblem ->
                        Notice(
                            stringResource(R.string.checkin_problem_title),
                            stringResource(R.string.checkin_problem_body),
                            PattacareIcons.Alert,
                            NoticeTone.Info,
                        )

                    is CheckInToday.None -> Unit
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val before = today is CheckInToday.Ready || today is CheckInToday.NoInternet ||
                today is CheckInToday.ServiceProblem
            SmallText(stringResource(if (before) R.string.checkin_do_not_wait else R.string.checkin_call_if_unwell))
            when (today) {
                is CheckInToday.Ready ->
                    PrimaryButton(
                        stringResource(
                            if (state.answers.isEmpty()) R.string.checkin_start else R.string.checkin_continue,
                        ),
                        actions.onStart,
                    )

                is CheckInToday.Done ->
                    if (today.photoWaiting) {
                        PrimaryButton(stringResource(R.string.checkin_photo_send), actions.photo.onSend)
                    }

                CheckInToday.NoInternet, is CheckInToday.ServiceProblem ->
                    PrimaryButton(stringResource(R.string.checkin_try_again), actions.onTryAgain)

                else -> Unit
            }
        }
    }
}

@Composable
private fun subtitle(today: CheckInToday): String = when (today) {
    is CheckInToday.Ready ->
        today.checkIn.surgeryDay?.takeIf(::hasRoad)?.let { stringResource(R.string.checkin_surgery_day, it) }
            ?: stringResource(R.string.checkin_takes)

    is CheckInToday.None -> stringResource(R.string.checkin_none)

    is CheckInToday.CannotShow -> stringResource(R.string.checkin_cannot_title)

    CheckInToday.NoInternet -> stringResource(R.string.checkin_needs_internet)

    else -> stringResource(R.string.checkin_problem)
}

@Composable
internal fun SmallText(text: String) = Text(
    text,
    Modifier.fillMaxWidth(),
    style = MaterialTheme.typography.bodyLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
)

@Composable
private fun ReceivedScreen(state: CheckInUiState, page: CheckInPage.Received, actions: CheckInActions) {
    Column(Modifier.fillMaxSize()) {
        FillingScroll(Modifier.weight(1f), Arrangement.Top) {
            val thanks =
                state.firstName?.let { stringResource(R.string.checkin_thank_you, it) }
                    ?: stringResource(R.string.checkin_thank_you_plain)
            val message = if (page.photo) stringResource(R.string.checkin_photo_received) else page.message
            Hero(thanks, message, logo = false)
            Column(
                Modifier.padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                ReminderCard(state, actions.onRemind)
                Notice(
                    stringResource(
                        if (page.photo) R.string.checkin_photo_not_looked_at else R.string.checkin_received_title,
                    ),
                    stringResource(
                        if (page.photo) R.string.checkin_photo_call_or_unwell else R.string.checkin_call_if_unwell,
                    ),
                    PattacareIcons.Alert,
                    NoticeTone.Info,
                )
                state.surgeryDay?.takeIf(::hasRoad)?.let { RecoveryRoad(it, done = true) }
            }
        }
        BottomButtons { PrimaryButton(stringResource(R.string.checkin_finish), actions.onFinish) }
    }
}
