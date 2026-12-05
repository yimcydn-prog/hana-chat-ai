package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.auth.AuthScreen
import com.example.auth.authStateFlow
import com.example.auth.signOutUser
import com.example.core.configureAppCheck
import com.example.data.ThemeMode
import com.example.ui.HanaViewModel
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideoCallScreen
import com.example.ui.screens.VoiceModeScreen
import com.example.ui.theme.HanaTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

private enum class HanaDestination {
    CHAT,
    VOICE_MODE,
    VIDEO_CALL,
    SETTINGS
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Configure Firebase App Check with launch intent BEFORE Compose UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        setContent {
            HanaRoot()
        }
    }
}

@Composable
private fun HanaRoot() {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val user = currentUser
    if (user == null) {
        HanaTheme(darkTheme = true) {
            Surface {
                AuthScreen(onAuthSuccess = {})
            }
        }
    } else {
        key(user.uid) {
            AuthenticatedHanaApp(currentUserId = user.uid)
        }
    }
}

@Composable
private fun AuthenticatedHanaApp(currentUserId: String) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: HanaViewModel = viewModel(
        key = currentUserId,
        factory = HanaViewModel.provideFactory(app, currentUserId)
    )

    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val themeMode = ThemeMode.fromCode(profile?.themeMode)
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    var destination by remember { mutableStateOf(HanaDestination.CHAT) }

    HanaTheme(darkTheme = darkTheme) {
        Surface {
            when (destination) {
                HanaDestination.CHAT -> ChatScreen(
                    viewModel = viewModel,
                    onOpenVoiceMode = { destination = HanaDestination.VOICE_MODE },
                    onOpenVideoCall = { destination = HanaDestination.VIDEO_CALL },
                    onOpenSettings = { destination = HanaDestination.SETTINGS }
                )

                HanaDestination.VOICE_MODE -> VoiceModeScreen(
                    viewModel = viewModel,
                    onBack = { destination = HanaDestination.CHAT }
                )

                HanaDestination.VIDEO_CALL -> VideoCallScreen(
                    viewModel = viewModel,
                    onEndCall = { destination = HanaDestination.CHAT }
                )

                HanaDestination.SETTINGS -> SettingsScreen(
                    viewModel = viewModel,
                    onBack = { destination = HanaDestination.CHAT },
                    onSignOut = {
                        viewModel.voiceManager.stopListening()
                        viewModel.voiceManager.stopSpeaking()
                        signOutUser(credentialManager, scope)
                    }
                )
            }
        }
    }
}
