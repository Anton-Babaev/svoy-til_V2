package ru.svoytil.v2.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ru.svoytil.v2.ui.screens.calendar.CalendarDayScreen
import ru.svoytil.v2.ui.screens.calendar.CalendarEventEditorScreen
import ru.svoytil.v2.ui.screens.calendar.CalendarScreen
import ru.svoytil.v2.ui.screens.chat.ChatScreen
import ru.svoytil.v2.ui.screens.contacts.ContactDetailScreen
import ru.svoytil.v2.ui.screens.contacts.ContactEditScreen
import ru.svoytil.v2.ui.screens.contacts.ContactsScreen
import ru.svoytil.v2.ui.screens.content.ApprovalScreen
import ru.svoytil.v2.ui.screens.content.ContentAssistantScreen
import ru.svoytil.v2.ui.screens.content.ContentEditorScreen
import ru.svoytil.v2.ui.screens.content.ContentGeneratorScreen
import ru.svoytil.v2.ui.screens.content.ContentListScreen
import ru.svoytil.v2.ui.screens.content.PublishScreen
import ru.svoytil.v2.ui.screens.dashboard.DashboardScreen
import ru.svoytil.v2.ui.screens.documents.DocumentsScreen
import ru.svoytil.v2.ui.screens.search.SearchScreen
import ru.svoytil.v2.ui.screens.secrets.SecretDetailScreen
import ru.svoytil.v2.ui.screens.secrets.SecretEditorScreen
import ru.svoytil.v2.ui.screens.secrets.SecretsScreen
import ru.svoytil.v2.ui.screens.settings.FeaturesScreen
import ru.svoytil.v2.ui.screens.settings.SettingsScreen
import ru.svoytil.v2.ui.screens.settings.DiagnosticsScreen
import ru.svoytil.v2.ui.screens.settings.PhrasesScreen
import ru.svoytil.v2.ui.screens.settings.UpdateScreen

/**
 * Единый NavHost: маршруты типизированы sealed class Route (06 §2.2).
 * Аргументы — id (UUID) / date; возврат через back stack.
 */
@Composable
fun AppNavGraph(
    navController: NavHostController = rememberNavController(),
) {
    val back: () -> Unit = { navController.popBackStack() }
    val navigate: (Route) -> Unit = { navController.navigate(it.route()) }

    NavHost(
        navController = navController,
        startDestination = Route.Dashboard.route(),
    ) {
        composable(Route.Dashboard.pattern) {
            DashboardScreen(onNavigate = navigate)
        }
        composable(
            route = Route.Search.PATTERN,
            arguments = listOf(
                navArgument(Route.Search.ARG_QUERY) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) {
            SearchScreen(onBack = back, onNavigate = navigate)
        }
        composable(Route.ContentList.pattern) {
            ContentListScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.ContentCreate.PATTERN,
            arguments = listOf(navArgument(Route.ContentCreate.ARG_TYPE) { type = NavType.StringType }),
        ) {
            ContentEditorScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.ContentEdit.PATTERN,
            arguments = listOf(navArgument(Route.ContentEdit.ARG_ID) { type = NavType.StringType }),
        ) {
            ContentEditorScreen(onBack = back, onNavigate = navigate)
        }
        composable(Route.ContentGenerate.pattern) {
            ContentGeneratorScreen(onBack = back)
        }
        composable(Route.ContentApproval.pattern) {
            ApprovalScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.ContentAssistant.PATTERN,
            arguments = listOf(navArgument(Route.ContentAssistant.ARG_TYPE) { type = NavType.StringType }),
        ) {
            ContentAssistantScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.ContentPublish.PATTERN,
            arguments = listOf(navArgument(Route.ContentPublish.ARG_ID) { type = NavType.StringType }),
        ) {
            PublishScreen(onBack = back)
        }
        composable(Route.Calendar.pattern) {
            CalendarScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.CalendarDay.PATTERN,
            arguments = listOf(navArgument(Route.CalendarDay.ARG_DATE) { type = NavType.StringType }),
        ) {
            CalendarDayScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.CalendarCreate.PATTERN,
            arguments = listOf(
                navArgument(Route.CalendarCreate.ARG_TYPE) { type = NavType.StringType },
                navArgument(Route.CalendarCreate.ARG_DATE) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) {
            CalendarEventEditorScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.CalendarEdit.PATTERN,
            arguments = listOf(navArgument(Route.CalendarEdit.ARG_ID) { type = NavType.StringType }),
        ) {
            CalendarEventEditorScreen(onBack = back, onNavigate = navigate)
        }
        composable(Route.Contacts.pattern) {
            ContactsScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.ContactDetail.PATTERN,
            arguments = listOf(navArgument(Route.ContactDetail.ARG_ID) { type = NavType.StringType }),
        ) {
            ContactDetailScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.ContactEdit.PATTERN,
            arguments = listOf(navArgument(Route.ContactEdit.ARG_ID) { type = NavType.StringType }),
        ) {
            ContactEditScreen(onBack = back)
        }
        composable(Route.Secrets.pattern) {
            SecretsScreen(onBack = back, onNavigate = navigate)
        }
        composable(Route.SecretCreate.pattern) {
            SecretEditorScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.SecretDetail.PATTERN,
            arguments = listOf(navArgument(Route.SecretDetail.ARG_ID) { type = NavType.StringType }),
        ) {
            SecretDetailScreen(onBack = back, onNavigate = navigate)
        }
        composable(
            route = Route.SecretEdit.PATTERN,
            arguments = listOf(navArgument(Route.SecretEdit.ARG_ID) { type = NavType.StringType }),
        ) {
            SecretEditorScreen(onBack = back, onNavigate = navigate)
        }
        composable(Route.Documents.pattern) {
            DocumentsScreen(onBack = back)
        }
        composable(Route.Chat.pattern) {
            ChatScreen(
                onBack = back,
                onNavigate = navigate,
                onNavigateToApproval = {
                    // После «отправь на генерацию» сбрасываем стек до дашборда,
                    // чтобы «Назад» из согласования вернул на дашборд, а не в чат.
                    navController.popBackStack(Route.Dashboard.route(), inclusive = false)
                    navController.navigate(Route.ContentApproval.route())
                },
            )
        }
        composable(Route.Settings.pattern) {
            SettingsScreen(onBack = back, onNavigate = navigate)
        }
        composable(Route.SettingsFeatures.pattern) {
            FeaturesScreen(onBack = back)
        }
        composable(Route.SettingsUpdate.pattern) {
            UpdateScreen(onBack = back)
        }
        composable(Route.SettingsDiagnostics.pattern) {
            DiagnosticsScreen(onBack = back)
        }
        composable(Route.SettingsPhrases.pattern) {
            PhrasesScreen(onBack = back)
        }
    }
}
