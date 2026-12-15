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

            CheckInPage.Review -> {
                BackHandler(onBack = actions.onBack)
                ReviewScreen(state, actions)
            }

            is CheckInPage.Received -> {
                BackHandler(onBack = actions.onFinish)
                ReceivedScreen(state, page.message, actions)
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
                Hero(greeting(state), subtitle(today))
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

                CheckInToday.NoInternet, is CheckInToday.ServiceProblem ->
                    PrimaryButton(stringResource(R.string.checkin_try_again), actions.onTryAgain)

                else -> Unit
            }
        }
    }
}

@Composable
private fun greeting(state: CheckInUiState): String {
    val (named, plain) =
        when (state.time.hour) {
            in 4..11 -> R.string.checkin_good_morning to R.string.checkin_good_morning_plain
            in 12..16 -> R.string.checkin_good_afternoon to R.string.checkin_good_afternoon_plain
            else -> R.string.checkin_good_evening to R.string.checkin_good_evening_plain
        }
    return state.firstName?.let { stringResource(named, it) } ?: stringResource(plain)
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

/** The teal top of the page: white on teal in light and dark. */
@Composable
internal fun Hero(title: String, text: String, logo: Boolean = true) {
    Column(
        Modifier.fillMaxWidth().background(
            PattacareTeal,
        ).padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 26.dp),
    ) {
        if (logo) {
            Surface(Modifier.padding(bottom = 20.dp), shape = RoundedCornerShape(16.dp), color = Paper) {
                PattacareLogo(Modifier.padding(8.dp).size(42.dp), darkVariant = false)
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 32.sp, lineHeight = 38.sp),
            color = Paper,
            modifier = Modifier.semantics { heading() },
        )
        Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = Paper)
    }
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
private fun ReceivedScreen(state: CheckInUiState, message: String, actions: CheckInActions) {
    Column(Modifier.fillMaxSize()) {
        FillingScroll(Modifier.weight(1f), Arrangement.Top) {
            val thanks =
                state.firstName?.let { stringResource(R.string.checkin_thank_you, it) }
                    ?: stringResource(R.string.checkin_thank_you_plain)
            Hero(thanks, message, logo = false)
            Column(
                Modifier.padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Notice(
                    stringResource(R.string.checkin_received_title),
                    stringResource(R.string.checkin_call_if_unwell),
                    PattacareIcons.Alert,
                    NoticeTone.Info,
                )
                state.surgeryDay?.takeIf(::hasRoad)?.let { RecoveryRoad(it, done = true) }
            }
        }
        BottomButtons { PrimaryButton(stringResource(R.string.checkin_finish), actions.onFinish) }
    }
}
