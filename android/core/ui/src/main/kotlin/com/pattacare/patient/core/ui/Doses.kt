package com.pattacare.patient.core.ui

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.FormCard
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.Notice
import com.pattacare.patient.core.designsystem.component.NoticeTone
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.model.Dose
import com.pattacare.patient.core.model.DoseAnswer
import com.pattacare.patient.core.model.DoseStatus
import com.pattacare.patient.core.model.SkipReason
import java.time.format.DateTimeFormatter
import java.util.Locale

fun SkipReason.label(): Int = when (this) {
    SkipReason.UNWELL -> R.string.ui_reason_unwell
    SkipReason.FORGOT -> R.string.ui_reason_forgot
    SkipReason.RAN_OUT -> R.string.ui_reason_ran_out
    SkipReason.DOCTOR_STOPPED -> R.string.ui_reason_doctor_stopped
    SkipReason.OTHER -> R.string.ui_reason_other
}

/** Asks why a dose is skipped. The reason is optional. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkipSheet(doseId: String, medicine: String, onConfirm: (SkipReason?) -> Unit, onCancel: () -> Unit) {
    var reason by rememberSaveable(doseId) { mutableStateOf<SkipReason?>(null) }
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.ui_skip_title, medicine),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.ui_skip_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkipReason.entries.forEach { option ->
                    val selected = reason == option
                    val colors = MaterialTheme.colorScheme
                    val background = if (selected) colors.primaryContainer else colors.surfaceContainerLow
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                background,
                                RoundedCornerShape(14.dp),
                            ).selectable(selected = selected, role = Role.RadioButton) {
                                reason =
                                    if (selected) null else option
                            }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Text(
                            stringResource(option.label()),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 12.dp),
                        )
                    }
                }
            }
            PrimaryButton(stringResource(R.string.ui_skip_confirm), {
                onConfirm(reason)
            }, Modifier.fillMaxWidth())
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                QuietButton(stringResource(R.string.ui_cancel), onCancel)
            }
        }
    }
}

/** What happened to an answer, shown once in the bar at the bottom of the screen. */
sealed interface DoseMessage {
    data class Answered(val doseId: String, val answer: DoseAnswer, val savedOnPhone: Boolean) : DoseMessage

    data class Refused(val text: String) : DoseMessage

    data object Undone : DoseMessage

    data object UndoNeedsInternet : DoseMessage
}

/** Shows [message], with "Undo" after an answer. */
suspend fun SnackbarHostState.show(message: DoseMessage, resources: Resources, onUndo: (doseId: String) -> Unit) {
    when (message) {
        is DoseMessage.Answered -> {
            val text =
                when {
                    message.savedOnPhone -> R.string.ui_saved_on_phone
                    message.answer == DoseAnswer.TAKEN -> R.string.ui_marked_taken
                    else -> R.string.ui_marked_skipped
                }
            val result =
                showSnackbar(
                    resources.getString(text),
                    resources.getString(R.string.ui_undo),
                    duration = SnackbarDuration.Long,
                )
            if (result == SnackbarResult.ActionPerformed) onUndo(message.doseId)
        }

        is DoseMessage.Refused -> showSnackbar(message.text, duration = SnackbarDuration.Long)

        DoseMessage.Undone -> showSnackbar(resources.getString(R.string.ui_undone))

        DoseMessage.UndoNeedsInternet -> showSnackbar(resources.getString(R.string.ui_undo_needs_internet))
    }
}
