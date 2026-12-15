package com.pattacare.patient.feature.signin

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.pattacare.patient.core.designsystem.PattacareLogo
import com.pattacare.patient.core.designsystem.component.IconBadge
import com.pattacare.patient.core.designsystem.component.PattacareIcons
import com.pattacare.patient.core.designsystem.component.PrimaryButton
import com.pattacare.patient.core.designsystem.component.SecondaryButton
import com.pattacare.patient.core.designsystem.theme.PattacareTeal
import com.pattacare.patient.core.designsystem.theme.PattacareTheme

private val HeroEnd = Color(0xFF2A7F94)

@Composable
internal fun WelcomeScreen(
    onSignIn: () -> Unit,
    onSetUp: () -> Unit,
    hospitalPhone: String?,
    modifier: Modifier = Modifier,
) {
    LightStatusBarIcons()
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Hero()
                Column(
                    Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Feature(PattacareIcons.Pill, stringResource(R.string.signin_welcome_feature_medicines))
                    Feature(PattacareIcons.HeartPulse, stringResource(R.string.signin_welcome_feature_readings))
                    Feature(PattacareIcons.Checklist, stringResource(R.string.signin_welcome_feature_checkin))
                }
            }
            Column(
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrimaryButton(stringResource(R.string.signin_sign_in), onSignIn)
                SecondaryButton(stringResource(R.string.signin_first_time), onSetUp)
                HelpRow(hospitalPhone)
            }
        }
    }
}

@Composable
private fun Hero() {
    Box(
        Modifier
            .fillMaxWidth()
            .background(
                Brush.linearGradient(listOf(PattacareTeal, HeroEnd)),
                RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp),
            ).windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = 28.dp, bottom = 36.dp, start = 24.dp, end = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier.size(96.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    PattacareLogo(Modifier.size(64.dp), darkVariant = false)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.signin_welcome_title),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.signin_welcome_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = Color.White.copy(alpha = 0.92f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Feature(icon: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconBadge(icon)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
    }
}

/** The teal header runs under the status bar, so its icons are white here. */
@Composable
private fun LightStatusBarIcons() {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, view) {
        val controller = WindowCompat.getInsetsController(window, view)
        val before = controller.isAppearanceLightStatusBars
        controller.isAppearanceLightStatusBars = false
        onDispose { controller.isAppearanceLightStatusBars = before }
    }
}

@Preview
@Composable
private fun WelcomePreview() {
    PattacareTheme { WelcomeScreen({}, {}, hospitalPhone = "+910000000000") }
}
