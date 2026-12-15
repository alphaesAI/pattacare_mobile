package com.pattacare.patient.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pattacare.patient.core.designsystem.PattacareLogo
import com.pattacare.patient.core.designsystem.theme.Paper
import com.pattacare.patient.core.designsystem.theme.PattacareTeal
import java.time.LocalTime

private const val LARGE_TEXT = 1.3f

/** Two things side by side no longer fit, so they go below each other. */
@Composable
fun largeText(): Boolean = LocalDensity.current.fontScale > LARGE_TEXT

/** "Good morning, Asha", or without the name while it is not known. */
@Composable
fun greeting(time: LocalTime, firstName: String?): String {
    val (named, plain) =
        when (time.hour) {
            in 4..11 -> R.string.ui_good_morning to R.string.ui_good_morning_plain
            in 12..16 -> R.string.ui_good_afternoon to R.string.ui_good_afternoon_plain
            else -> R.string.ui_good_evening to R.string.ui_good_evening_plain
        }
    return firstName?.let { stringResource(named, it) } ?: stringResource(plain)
}

/**
 * The teal top of a page: white on teal in light and dark. [beside] stands next to the logo, and
 * [strong] is the line that matters most.
 */
@Composable
fun Hero(title: String, text: String?, logo: Boolean = true, beside: String? = null, strong: String? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(PattacareTeal)
            .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 26.dp),
    ) {
        if (logo) {
            Row(
                Modifier.padding(bottom = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = Paper) {
                    PattacareLogo(Modifier.padding(8.dp).size(42.dp), darkVariant = false)
                }
                if (beside != null) Text(beside, style = MaterialTheme.typography.bodyLarge, color = Paper)
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 32.sp, lineHeight = 38.sp),
            color = Paper,
            modifier = Modifier.semantics { heading() },
        )
        if (text != null) {
            Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = Paper)
        }
        if (strong != null) {
            Text(strong, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge, color = Paper)
        }
    }
}
