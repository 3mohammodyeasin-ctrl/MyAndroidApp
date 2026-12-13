package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.UserPreferences
import com.example.data.AppBrandingSettings
import com.example.data.YaseenRepository
import com.example.ui.AppShell
import com.example.ui.auth.AuthScreen
import com.example.ui.theme.YaseenEnterpriseTheme
import com.example.ui.viewmodel.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppContent()
        }
    }
}

private sealed interface AppBootstrapState {
    data object Initializing : AppBootstrapState
    data class Ready(
        val initialUser: FirebaseUser?,
        val firestore: FirebaseFirestore,
        val cachedBranding: AppBrandingSettings,
    ) : AppBootstrapState
}

@Composable
private fun AppContent() {
    val context = LocalContext.current.applicationContext
    var bootstrapState by remember { mutableStateOf<AppBootstrapState>(AppBootstrapState.Initializing) }

    LaunchedEffect(Unit) {
        val ready = withContext(Dispatchers.IO) {
            FirebaseApp.initializeApp(context)
            val auth = Firebase.auth
            val dbId = context.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            val (c, f, s) = runCatching { UserPreferences(context).cachedBrandingFlow.first() }
                .getOrDefault(Triple("CRIMSON", "MODERN", "STANDARD"))
            AppBootstrapState.Ready(
                initialUser = auth.currentUser,
                firestore = db,
                cachedBranding = AppBrandingSettings(colorPreset = c, fontPreset = f, fontScale = s),
            )
        }
        bootstrapState = ready
    }

    val branding = (bootstrapState as? AppBootstrapState.Ready)?.cachedBranding ?: AppBrandingSettings()
    YaseenEnterpriseTheme(branding = branding) {
        when (val state = bootstrapState) {
            AppBootstrapState.Initializing -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            is AppBootstrapState.Ready -> {
                AuthenticatedRoot(
                    initialUser = state.initialUser,
                    firestore = state.firestore,
                )
            }
        }
    }
}

@Composable
private fun AuthenticatedRoot(
    initialUser: FirebaseUser?,
    firestore: FirebaseFirestore,
) {
    var currentUser by remember { mutableStateOf(initialUser) }

    DisposableEffect(Unit) {
        val auth = Firebase.auth
        currentUser = auth.currentUser
        val listener = FirebaseAuth.AuthStateListener { fa ->
            currentUser = fa.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        val uid = user.uid
        key(uid) {
            val viewModel: MainViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        MainViewModel(
                            repository = YaseenRepository(db = firestore),
                            preferences = UserPreferences(app),
                            currentUserId = uid,
                        )
                    }
                },
            )
            AppShell(viewModel = viewModel)
        }
    }
}
