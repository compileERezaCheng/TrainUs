package com.compileerezacheng.trainus

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.domain.GroupInviteLink
import com.compileerezacheng.trainus.ui.theme.TrainUsTheme
import com.compileerezacheng.trainus.ui.TrainUsApp
import com.compileerezacheng.trainus.ui.withAppLanguage

class MainActivity : ComponentActivity() {
    private var inviteToken by mutableStateOf<String?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withAppLanguage())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        inviteToken = if (savedInstanceState == null) inviteFrom(intent) else savedInstanceState.getString("groupInvite")
        enableEdgeToEdge()
        val repository = LocalWorkoutRepository(applicationContext)
        setContent {
            TrainUsTheme {
                TrainUsApp(repository = repository, inviteToken = inviteToken, onInviteHandled = { inviteToken = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        inviteFrom(intent)?.let { inviteToken = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("groupInvite", inviteToken)
        super.onSaveInstanceState(outState)
    }

    private fun inviteFrom(intent: Intent): String? =
        if (intent.action == Intent.ACTION_VIEW) intent.dataString?.let(GroupInviteLink::parse) else null
}
