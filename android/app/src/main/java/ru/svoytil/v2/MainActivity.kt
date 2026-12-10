package ru.svoytil.v2

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.AndroidEntryPoint
import ru.svoytil.v2.data.datastore.PreferencesDataStore
import ru.svoytil.v2.data.security.TokenStorage
import ru.svoytil.v2.domain.model.ThemeMode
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
                    AppNavGraph()
                } else {
                    RegistrationScreen(onRegistered = { registered = true })
                }
            }
        }
    }
}
