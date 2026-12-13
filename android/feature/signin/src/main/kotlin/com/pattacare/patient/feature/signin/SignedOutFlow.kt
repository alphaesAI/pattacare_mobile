package com.pattacare.patient.feature.signin

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.serialization.Serializable

@Serializable private data object WelcomeRoute

@Serializable private data object SignInRoute

@Serializable private data object SetupRoute

@Serializable private data object ForgotRoute

/**
 * Everything a patient sees before signing in. When the app signed them out because the session
 * ended ([expired]), it opens straight on "Sign in" with a short explanation.
 */
@Composable
fun SignedOutFlow(expired: Boolean, hospitalPhone: String?) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = if (expired) SignInRoute else WelcomeRoute) {
        composable<WelcomeRoute> {
            WelcomeScreen(
                onSignIn = { nav.navigate(SignInRoute) },
                onSetUp = { nav.navigate(SetupRoute) },
                hospitalPhone = hospitalPhone,
            )
        }
        composable<SignInRoute> {
            SignInEntry(
                expired = expired,
                hospitalPhone = hospitalPhone,
                onBack = if (nav.previousBackStackEntry != null) ({ nav.popBackStack() }) else null,
                onForgot = { nav.navigate(ForgotRoute) },
            )
        }
        composable<SetupRoute> {
            SetupEntry(onLeave = { nav.popBackStack() })
        }
        composable<ForgotRoute> {
            ForgotPasswordScreen(
                hospitalPhone = hospitalPhone,
                onBack = { nav.popBackStack() },
                onHaveCode = {
                    nav.navigate(SetupRoute) { popUpTo(ForgotRoute) { inclusive = true } }
                },
            )
        }
    }
}
