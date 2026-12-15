package com.pattacare.patient.feature.checkin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.model.AnswerUnit
import com.pattacare.patient.core.model.CheckInAnswer
import com.pattacare.patient.core.model.CheckInStep
import com.pattacare.patient.core.model.Temperature
import java.math.BigDecimal
import java.math.RoundingMode

/** Digits and one decimal point. Digits of other scripts become 0 to 9; a comma is a point. */
internal class AmountInput(private val decimals: Int) : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val before = asCharSequence().toString()
        val after = clean(before)
        if (after != before) replace(0, length, after)
    }

    fun clean(text: String): String {
        val plain =
            text.mapNotNull { c ->
                when {
                    c.isDigit() -> '0' + Character.digit(c, 10)
                    c == '.' || c == ',' -> '.'
                    else -> null
                }
            }.joinToString("")
        val whole = plain.substringBefore('.').take(MAX_DIGITS)
        if (decimals == 0 || '.' !in plain) return whole
        return whole + "." + plain.substringAfter('.').filter { it != '.' }.take(decimals)
    }

    private companion object {
        const val MAX_DIGITS = 4
    }
}

/**
 * The number "−" and "+" start from when nothing is typed: an ordinary value, so few taps are
 * needed. Amounts without an ordinary value, such as drain output, are only typed.
 */
private val START =
    mapOf(
        Temperature.CELSIUS to BigDecimal("37.0"),
        Temperature.FAHRENHEIT to BigDecimal("98.6"),
        "/min" to BigDecimal(70),
    )

/** What the slider covers. Anything the hospital allows outside it can be typed. */
private val SLIDER = mapOf(Temperature.CELSIUS to 35f..41f, Temperature.FAHRENHEIT to 95f..105.8f)

@Composable
internal fun MeasurementScreen(question: CheckInStep.Measurement, state: CheckInUiState, actions: CheckInActions) {
    val saved = state.answers[question.id] as? CheckInAnswer.Amount
    var unitCode by rememberSaveable(question.id) { mutableStateOf(saved?.unit ?: question.units.first().code) }
    val unit = question.units.first { it.code == unitCode }
    val field = rememberTextFieldState(saved?.value?.toPlainString().orEmpty())
    var wrong by rememberSaveable(question.id) { mutableStateOf(false) }
    val typed = field.text.toString()
    val focus = LocalFocusManager.current
    val temperature = question.units.any { it.code == Temperature.CELSIUS }

    fun set(value: BigDecimal) {
        wrong = false
        field.setTextAndPlaceCursorAtEnd(value.setScale(unit.decimals, RoundingMode.HALF_UP).toPlainString())
    }

    val next = {
        focus.clearFocus()
        val value = unit.read(typed)
        wrong = typed.isNotEmpty() && value == null
        if (!wrong) {
            // Nothing typed: the saved "not sure" counts, or the patient is asked for an answer.
            actions.onNext(value?.let { CheckInAnswer.Amount(it, unit.code) })
        }
    }
    StepFrame(
        state,
        question.label,
        actions,
        hint =
        stringResource(
            when {
                unit.code in SLIDER -> R.string.checkin_temperature_hint
                unit.code in START -> R.string.checkin_number_hint
                else -> R.string.checkin_type_hint
            },
        ),
        needed = stringResource(R.string.checkin_type_first),
        onNext = next,
        below = {
            QuietButton(
                stringResource(if (temperature) R.string.checkin_no_thermometer else R.string.checkin_not_sure),
                { actions.onNext(CheckInAnswer.NotSure) },
            )
        },
    ) {
        if (question.units.size > 1) {
            UnitSwitch(question.units, unit) { chosen ->
                if (chosen.code != unit.code) {
                    switched(typed, unit, chosen)?.let { field.setTextAndPlaceCursorAtEnd(it.toPlainString()) }
                    wrong = false
                    unitCode = chosen.code
                }
            }
        }
        val start = START[unit.code]
        val value = typed.toBigDecimalOrNull()
        val step = if (unit.decimals == 0) BigDecimal.ONE else BigDecimal("0.1")
        val numberAndButtons: @Composable ColumnScope.() -> Unit = {
            key(unit.code) { NumberBox(field, unit, question.shortLabel, wrong) }
            if (start != null) {
                // From an empty field or a typing mistake: the ordinary value, never the nearest limit.
                fun stepped(by: BigDecimal) = unit.read(typed)?.let { (it + by).coerceIn(unit.min, unit.max) } ?: start
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StepButton("−", stringResource(R.string.checkin_lower)) { set(stepped(-step)) }
                    StepButton("+", stringResource(R.string.checkin_higher)) { set(stepped(step)) }
                }
            }
        }
        val range = SLIDER[unit.code]
        if (range != null) {
            val shown = value?.toFloat()
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thermometer(shown?.let { (it - range.start) / (range.endInclusive - range.start) })
                Column(verticalArrangement = Arrangement.spacedBy(16.dp), content = numberAndButtons)
            }
            val name = question.shortLabel
            Slider(
                value = (shown ?: start!!.toFloat()).coerceIn(range),
                onValueChange = { set(it.toBigDecimal()) },
                valueRange = range,
                colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.padding(top = 10.dp).semantics { contentDescription = name },
            )
        } else {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (unit.code == "/min") Heart()
                numberAndButtons()
            }
        }
        if (wrong) {
            ProblemText(
                stringResource(
                    R.string.checkin_number_wrong,
                    unit.min.toPlainString(),
                    unit.max.toPlainString(),
                    unit.label,
                ),
            )
        }
    }
}

/**
 * The number after the switch between °C and °F. A number that only makes sense in the new unit
 * was typed before the patient noticed the unit, so it stays as it is. Null: leave it.
 */
internal fun switched(typed: String, from: AnswerUnit, to: AnswerUnit): BigDecimal? {
    if (to.read(typed) != null) return null
    return from.read(typed)?.let { Temperature.convert(it, from.code, to.code) }
}

@Composable
private fun UnitSwitch(units: List<AnswerUnit>, current: AnswerUnit, onUnit: (AnswerUnit) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 18.dp).selectableGroup(),
        horizontalArrangement = Arrangement.Center,
    ) {
        Row(
            Modifier
                .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(18.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (unit in units) {
                AnswerButton(
                    unit == current,
                    { onUnit(unit) },
                    Modifier.widthIn(min = 96.dp),
                    minHeight = 48.dp,
                    corner = 14.dp,
                ) {
                    Text(unit.label, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun NumberBox(field: TextFieldState, unit: AnswerUnit, name: String, wrong: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            state = field,
            modifier = Modifier.widthIn(min = 96.dp, max = 150.dp).semantics { contentDescription = name },
            textStyle =
            MaterialTheme.typography.headlineMedium.copy(
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            placeholder = { Text("– –", Modifier.fillMaxWidth(), fontSize = 36.sp, textAlign = TextAlign.Center) },
            isError = wrong,
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation = AmountInput(unit.decimals),
            keyboardOptions =
            KeyboardOptions(
                keyboardType = if (unit.decimals == 0) KeyboardType.Number else KeyboardType.Decimal,
                imeAction = ImeAction.Done,
            ),
            shape = RoundedCornerShape(16.dp),
        )
        Text(unit.label, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun StepButton(sign: String, name: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick,
        Modifier.size(64.dp).semantics { contentDescription = name },
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(0.dp),
    ) {
        Text(sign, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun WordsScreen(question: CheckInStep.ShortText, state: CheckInUiState, actions: CheckInActions) {
    val saved = (state.answers[question.id] as? CheckInAnswer.Words)?.text.orEmpty()
    val field = rememberTextFieldState(saved)
    val focus = LocalFocusManager.current
    StepFrame(
        state,
        question.label,
        actions,
        centered = false,
        onNext = {
            focus.clearFocus()
            actions.onNext(CheckInAnswer.Words(field.text.toString().trim()))
        },
    ) {
        Text(
            stringResource(
                if (question.required) R.string.checkin_words_label_needed else R.string.checkin_words_label,
            ),
            Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        OutlinedTextField(
            state = field,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 180.dp).semantics {
                contentDescription = question.label
            },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 27.sp),
            inputTransformation = InputTransformation.maxLength(question.maxLength),
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 5),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            shape = RoundedCornerShape(20.dp),
        )
        Text(
            stringResource(R.string.checkin_words_count, field.text.length, question.maxLength),
            Modifier.fillMaxWidth().padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}
