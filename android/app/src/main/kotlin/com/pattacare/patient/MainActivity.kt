package com.pattacare.patient

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.core.reminders.Reminders
import com.pattacare.patient.feature.signin.SignedOutFlow
import com.pattacare.patient.navigation.PattacareApp
import com.pattacare.patient.navigation.ReminderTap
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val root: RootViewModel by viewModels()

    /** Set when a reminder was tapped: its tab opens. */
    private val opened = mutableStateOf<ReminderTap?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash stays until the app knows whether the patient is signed in, so the sign-in
        // screen never flashes up for a patient who is already signed in.
        installSplashScreen().setKeepOnScreenCondition { root.session.value == SessionState.Loading }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val phone = BuildConfig.HOSPITAL_PHONE.ifBlank { null }
        // Not again when the phone is turned, or the app is opened from the recent apps.
        val again = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!again) readOpenRequest(intent)
        setContent {
            PattacareTheme {
                val session by root.session.collectAsStateWithLifecycle()
                when (val current = session) {
                    SessionState.Loading -> Unit

                    is SessionState.SignedOut -> SignedOutFlow(expired = current.expired, hospitalPhone = phone)

                    SessionState.SignedIn ->
                        PattacareApp(reminderTap = opened.value, onOpened = { opened.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readOpenRequest(intent)
    }

    private fun readOpenRequest(intent: Intent?) {
        when (intent?.getStringExtra(Reminders.EXTRA_OPEN)) {
            Reminders.OPEN_MEDICINES -> opened.value = ReminderTap.MEDICINES
            Reminders.OPEN_CHECK_IN -> opened.value = ReminderTap.CHECK_IN
        }
    }
}
