package com.compileerezacheng.trainus

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.data.VerifiedLogin
import androidx.core.view.WindowCompat
import com.compileerezacheng.trainus.ui.TrainUsApp
import com.compileerezacheng.trainus.ui.theme.TrainUsTheme
import com.compileerezacheng.trainus.ui.withAppLanguage
import com.google.firebase.auth.FirebaseAuth

class MainActivity : ComponentActivity() {
    private var notificationRoute by mutableStateOf<AppNotificationRoute?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withAppLanguage())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationCenter.createChannels(withAppLanguage())
        notificationRoute = NotificationCenter.route(intent)
        val settings = getSharedPreferences("appearance", Context.MODE_PRIVATE)
        val repository = LocalWorkoutRepository(applicationContext)
        VerifiedLogin.keepOpenSession(this, FirebaseAuth.getInstance().currentUser?.uid)
        setContent {
            var blackTheme by remember { mutableStateOf(settings.getBoolean("blackTheme", false)) }
            val dark = blackTheme || isSystemInDarkTheme()
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            TrainUsTheme(blackTheme = blackTheme) {
                // The screens without a Scaffold take their background and text colour from here.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    TrainUsApp(
                        repository = repository,
                        blackTheme = blackTheme,
                        onBlackThemeChange = {
                            settings.edit().putBoolean("blackTheme", it).apply()
                            blackTheme = it
                        },
                        notificationRoute = notificationRoute,
                        onNotificationRouteHandled = {
                            notificationRoute = null
                            NotificationCenter.clearRoute(intent)
                        },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        notificationRoute = NotificationCenter.route(intent)
    }

    override fun onResume() {
        super.onResume()
        NotificationCenter.appInForeground = true
        SocialPush.sync(this)
    }

    override fun onPause() {
        NotificationCenter.appInForeground = false
        super.onPause()
    }
}
