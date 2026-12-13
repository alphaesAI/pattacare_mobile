package com.pattacare.patient

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pattacare.patient.core.designsystem.theme.PattacareTheme
import com.pattacare.patient.core.model.SessionState
import com.pattacare.patient.feature.signin.SignedOutFlow
import com.pattacare.patient.navigation.PattacareApp
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val root: RootViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // The splash stays until the app knows whether the patient is signed in, so the sign-in
        // screen never flashes up for a patient who is already signed in.
        installSplashScreen().setKeepOnScreenCondition { root.session.value == SessionState.Loading }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val phone = BuildConfig.HOSPITAL_PHONE.ifBlank { null }
        setContent {
            PattacareTheme {
                val session by root.session.collectAsStateWithLifecycle()
                when (val current = session) {
                    SessionState.Loading -> Unit
                    is SessionState.SignedOut -> SignedOutFlow(expired = current.expired, hospitalPhone = phone)
                    SessionState.SignedIn -> PattacareApp()
                }
            }
        }
    }
}
