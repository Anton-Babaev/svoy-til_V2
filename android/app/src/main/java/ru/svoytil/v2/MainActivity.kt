package ru.svoytil.v2

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import ru.svoytil.v2.data.datastore.PreferencesDataStore
import ru.svoytil.v2.data.security.TokenStorage
import ru.svoytil.v2.domain.model.ThemeMode
import ru.svoytil.v2.service.AssistantAction
import ru.svoytil.v2.service.AssistantController
import ru.svoytil.v2.ui.navigation.AppNavGraph
import ru.svoytil.v2.ui.screens.onboarding.RegistrationScreen
import ru.svoytil.v2.ui.theme.SvoyTilTheme
import ru.svoytil.v2.worker.SyncScheduler
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var preferencesDataStore: PreferencesDataStore

    @Inject
    lateinit var tokenStorage: TokenStorage

    @Inject
    lateinit var assistantController: AssistantController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by preferencesDataStore.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> null
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            SvoyTilTheme(darkTheme = darkTheme) {
                var registered by remember { mutableStateOf(tokenStorage.deviceToken() != null) }
                LaunchedEffect(registered) {
                    if (registered) SyncScheduler.enqueueOneTime(applicationContext)
                }
                if (registered) {
                    MainNavHost()
                } else {
                    RegistrationScreen(onRegistered = { registered = true })
                }
            }
        }
    }

    @Composable
    private fun MainNavHost() {
        val navController = rememberNavController()
        // Голосовые команды ассистента (локальные кодовые фразы) → навигация/звонок.
        LaunchedEffect(Unit) {
            assistantController.actions.collect { action ->
                when (action) {
                    is AssistantAction.Navigate ->
                        runCatching { navController.navigate(action.route.route()) }
                    is AssistantAction.Dial -> {
                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${action.phoneNumber}"))
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching { startActivity(intent) }
                    }
                }
            }
        }
        AppNavGraph(navController = navController)
    }
}
