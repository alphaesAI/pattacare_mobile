package com.pattacare.patient.feature.readings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.model.Measure
import com.pattacare.patient.core.model.ReadingMistake
import com.pattacare.patient.core.model.ReadingRules
import com.pattacare.patient.core.model.ReadingType
import com.pattacare.patient.core.model.measures
import com.pattacare.patient.core.model.optional
import com.pattacare.patient.core.ui.label
import com.pattacare.patient.core.ui.largeText
import com.pattacare.patient.core.ui.number
import com.pattacare.patient.core.ui.text
import com.pattacare.patient.core.ui.unit
import com.pattacare.patient.core.ui.whenText
import kotlinx.coroutines.flow.drop
import java.time.Instant
import java.time.ZoneId
import com.pattacare.patient.core.ui.R as UiR

/**
 * Only digits, up to three of them, and one decimal where the number has one. Applied inside the
 * text field, together with the keyboard, like the sign-in fields.
 */
internal class NumberInput(private val decimal: Boolean) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val before = asCharSequence().toString()
        val after = clean(before)
        if (after != before) replace(0, length, after)
    }

    fun clean(text: String): String {
        // Digits of other scripts, such as Tamil, become 0 to 9; a comma counts as a point.
        val plain =
            text.mapNotNull { c ->
                when {
                    c.isDigit() -> '0' + Character.digit(c, 10)
                    c == '.' || c == ',' -> '.'
                    else -> null
                }
            }.joinToString("")
        val whole = plain.substringBefore('.').take(3)
        if (!decimal || '.' !in plain) return whole
        return whole + "." + plain.substringAfter('.').filter { it != '.' }.take(1)
    }
}

@Composable
internal fun FormScreen(
    form: ReadingsPage.Form,
    rules: ReadingRules?,
    now: Instant,
    zone: ZoneId,
    actions: ReadingsActions,
) {
    val fields = form.type.measures.associateWith { rememberTextFieldState() }
    var choosingTime by rememberSaveable { mutableStateOf(false) }
    val save = { actions.onSave(fields.mapValues { it.value.text.toString() }) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PageTitle(stringResource(form.type.label), actions.onBack)
            if (form.refused != null) {
                Notice(
                    stringResource(R.string.readings_not_saved),
                    form.refused,
                    PattacareIcons.Alert,
                    NoticeTone.Problem,
                )
            }
            FormCard {
                if (form.type == ReadingType.BLOOD_PRESSURE) {
                    // A mistake is explained below both numbers, over the full width.
                    val pair = listOf(Measure.SYSTOLIC, Measure.DIASTOLIC)
                    if (largeText()) {
                        for (measure in pair) {
                            val field = fields.getValue(measure)
                            NumberField(form.type, measure, field, form, save, actions, Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (measure in pair) {
                                val field = fields.getValue(measure)
                                NumberField(form.type, measure, field, form, save, actions, Modifier.weight(1f))
                            }
                        }
                    }
                    val mistake = pair.firstNotNullOfOrNull { measure ->
                        form.mistakes[measure]?.let { measure to it }
                    }
                    if (mistake != null) {
                        MistakeText(mistakeText(form.type, mistake.first, mistake.second))
                    } else {
                        Text(
                            stringResource(R.string.readings_bp_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                for (measure in form.type.measures - setOf(Measure.SYSTOLIC, Measure.DIASTOLIC)) {
                    NumberField(
                        form.type,
                        measure,
                        fields.getValue(measure),
                        form,
                        save,
                        actions,
                        Modifier.fillMaxWidth(),
                    )
                    form.mistakes[measure]?.let { MistakeText(mistakeText(form.type, measure, it)) }
                }
            }
            FormCard { WhenRow(whenText(form.measuredAt ?: now, now, zone, always = true)) { choosingTime = true } }
        }
        PrimaryButton(
            stringResource(R.string.readings_save),
            save,
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            loading = form.saving,
            loadingText = stringResource(R.string.readings_saving),
        )
    }
    if (choosingTime) {
        TimeDialog(
            start = form.measuredAt ?: now,
            now = now,
            days = rules?.maxAge?.toDays() ?: DEFAULT_DAYS,
            zone = zone,
            onChosen = {
                choosingTime = false
                actions.onTime(it)
            },
            onDismiss = { choosingTime = false },
        )
    }
}

@Composable
internal fun PageTitle(text: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconButton(
            onClick = onBack,
            colors =
            IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Icon(painterResource(PattacareIcons.Back), contentDescription = stringResource(R.string.readings_back))
        }
        Text(text, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    }
}

private fun nameOf(type: ReadingType, measure: Measure): Int = when (measure) {
    Measure.SYSTOLIC -> R.string.readings_top_number
    Measure.DIASTOLIC -> R.string.readings_bottom_number
    Measure.OXYGEN -> UiR.string.ui_oxygen
    Measure.PULSE -> if (measure in type.optional) R.string.readings_pulse_optional else UiR.string.ui_pulse
    Measure.WEIGHT -> UiR.string.ui_weight
}

@Composable
private fun NumberField(
    type: ReadingType,
    measure: Measure,
    state: TextFieldState,
    form: ReadingsPage.Form,
    onSave: () -> Unit,
    actions: ReadingsActions,
    modifier: Modifier,
) {
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.drop(1).collect { actions.onEdited(measure) } }
    val last = measure == type.measures.last()
    val unit =
        when (measure) {
            // "Top number" and "Bottom number" have no room for a unit, and the machine shows none.
            Measure.SYSTOLIC, Measure.DIASTOLIC -> null

            Measure.OXYGEN -> UiR.string.ui_unit_percent

            Measure.PULSE -> UiR.string.ui_unit_beats

            Measure.WEIGHT -> UiR.string.ui_unit_kg
        }
    OutlinedTextField(
        state = state,
        modifier = modifier,
        enabled = !form.saving,
        labelPosition = TextFieldLabelPosition.Above(),
        label = { Text(stringResource(nameOf(type, measure)), style = MaterialTheme.typography.titleSmall) },
        trailingIcon =
        unit?.let {
            {
                Text(
                    stringResource(it),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
            }
        },
        isError = measure in form.mistakes,
        inputTransformation = NumberInput(decimal = measure == Measure.WEIGHT),
        keyboardOptions =
        KeyboardOptions(
            keyboardType = if (measure == Measure.WEIGHT) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = if (last) ImeAction.Done else ImeAction.Next,
        ),
        onKeyboardAction = { default -> if (last) onSave() else default() },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = RoundedCornerShape(14.dp),
        textStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
    )
}

@Composable
private fun mistakeText(type: ReadingType, measure: Measure, mistake: ReadingMistake): String = when (mistake) {
    ReadingMistake.Missing -> stringResource(R.string.readings_mistake_missing)

    ReadingMistake.TopNotHigher -> stringResource(R.string.readings_mistake_top)

    is ReadingMistake.OutsideLimits ->
        stringResource(
            R.string.readings_mistake_limits,
            stringResource(if (measure == Measure.PULSE) UiR.string.ui_pulse else nameOf(type, measure)),
            number(mistake.lowest),
            number(mistake.highest),
        )
}

@Composable
private fun MistakeText(text: String) {
    Row(
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painterResource(PattacareIcons.Alert),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun WhenRow(text: String, onChange: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(
            painterResource(PattacareIcons.Clock),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.readings_when_title), style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
        QuietButton(stringResource(R.string.readings_change), onChange)
    }
}

/** The day, from today back as far as the backend accepts, and the time. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TimeDialog(
    start: Instant,
    now: Instant,
    days: Long,
    zone: ZoneId,
    onChosen: (Instant) -> Unit,
    onDismiss: () -> Unit,
) {
    val today = now.atZone(zone).toLocalDate()
    val first = start.atZone(zone)
    var daysAgo by rememberSaveable { mutableLongStateOf(today.toEpochDay() - first.toLocalDate().toEpochDay()) }
    val time = rememberTimePickerState(first.hour, first.minute, is24Hour = true)
    val chosen = today.minusDays(daysAgo).atTime(time.hour, time.minute).atZone(zone).toInstant()
    val future = chosen.isAfter(now)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.readings_when_title), style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (ago in 0 until days) {
                        FilterChip(
                            selected = daysAgo == ago,
                            onClick = { daysAgo = ago },
                            label = {
                                Text(
                                    dayText(today.minusDays(ago), today, short = true),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            },
                        )
                    }
                }
                TimeInput(time, Modifier.align(Alignment.CenterHorizontally))
                if (future) MistakeText(stringResource(R.string.readings_time_future))
            }
        },
        confirmButton = {
            PrimaryButton(stringResource(R.string.readings_use_time), { onChosen(chosen) }, enabled = !future)
        },
        dismissButton = { QuietButton(stringResource(R.string.readings_cancel), onDismiss, Modifier.fillMaxWidth()) },
    )
}

private const val DEFAULT_DAYS = 7L
