package com.pattacare.patient.feature.medicines

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.QuietButton
import com.pattacare.patient.core.model.Medicine
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val UNTIL: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(
        onClick = onBack,
        colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Icon(painterResource(PattacareIcons.Back), contentDescription = stringResource(R.string.medicines_back))
    }
}

/** Every prescription, with its times and end date. "When needed" medicines have no reminders. */
@Composable
internal fun AllMedicinesScreen(
    medicines: List<Medicine>,
    zone: ZoneId,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackButton(onBack)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.medicines_all_medicines),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
            }
        }
        items(medicines, key = { it.id }) { MedicineRow(it, zone) }
        item {
            Text(
                stringResource(R.string.medicines_all_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun MedicineRow(medicine: Medicine, zone: ZoneId) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        IconBadge(PattacareIcons.Pill)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(medicine.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val detail = listOfNotNull(medicine.dose, medicine.instructions).joinToString(" · ")
            if (detail.isNotEmpty()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(
                Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (medicine.times.isNotEmpty()) {
                    Tag(
                        medicine.times.joinToString(" · ") {
                            TIME.format(it)
                        },
                        strong = true,
                    )
                }
                if (medicine.asNeeded || medicine.times.isEmpty()) {
                    Tag(stringResource(R.string.medicines_when_needed))
                    Tag(stringResource(R.string.medicines_no_reminders))
                }
                medicine.ends?.let { Tag(stringResource(R.string.medicines_until, UNTIL.format(it.atZone(zone)))) }
            }
        }
    }
}

@Composable
private fun Tag(text: String, strong: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val background = if (strong) colors.primaryContainer else colors.surfaceContainerHighest
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = if (strong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
        Modifier
            .background(background, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Shown once, when reminders are on but not at exact times. */
@Composable
internal fun ExactTimesScreen(onOpenSetting: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(20.dp),
    ) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            IconBadge(PattacareIcons.Clock, size = 96)
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.medicines_exact_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.medicines_exact_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            listOf(R.string.medicines_exact_point_1, R.string.medicines_exact_point_2).forEach {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(PattacareIcons.CheckCircle),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp).background(MaterialTheme.colorScheme.background, CircleShape),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(it), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        PrimaryButton(stringResource(R.string.medicines_exact_yes), onOpenSetting, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        QuietButton(stringResource(R.string.medicines_exact_no), onNotNow, Modifier.fillMaxWidth())
    }
}
