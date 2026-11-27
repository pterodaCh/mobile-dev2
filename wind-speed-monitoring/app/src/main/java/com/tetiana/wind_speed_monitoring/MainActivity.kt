package com.tetiana.wind_speed_monitoring

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tetiana.wind_speed_monitoring.auth.AccessGuard
import com.tetiana.wind_speed_monitoring.auth.AuthScreen
import com.tetiana.wind_speed_monitoring.auth.RegisterScreen
import com.tetiana.wind_speed_monitoring.auth.SessionManager
import com.tetiana.wind_speed_monitoring.composables.MainMenuScreen
import com.tetiana.wind_speed_monitoring.composables.SettingsScreen
import com.tetiana.wind_speed_monitoring.composables.WindApp
import com.tetiana.wind_speed_monitoring.composables.diagnostics.DiagnosticsScreen
import com.tetiana.wind_speed_monitoring.composables.forecast.ForecastScreen
import com.tetiana.wind_speed_monitoring.composables.session.SessionScreen
import com.tetiana.wind_speed_monitoring.composables.map.EnergyMapScreen
import com.tetiana.wind_speed_monitoring.composables.telemetry.LiveTelemetryScreen
import com.tetiana.wind_speed_monitoring.composables.energy.MeasurementsScreen
import com.tetiana.wind_speed_monitoring.composables.energy.TurbinesScreen
import com.tetiana.wind_speed_monitoring.domain.model.Permission
import com.tetiana.wind_speed_monitoring.ui.theme.WindspeedmonitoringTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            WindspeedmonitoringTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    WindAppNavigation()
                }
            }
        }
    }
}

// Усі маршрути зібрані в одному місці
// Щоб додати екран, достатньо нової константи і ще одного composable у NavHost
object Routes {
    const val AUTH = "auth"
    const val REGISTER = "register"
    const val MENU = "menu"
    const val MONITORING = "monitoring"
    const val SETTINGS = "settings"
    const val TURBINES = "turbines"
    const val MEASUREMENTS = "turbines/{turbineId}"
    const val FORECAST = "forecast"
    const val SESSION = "session"
    const val DIAGNOSTICS = "diagnostics"
    const val TELEMETRY = "telemetry"
    const val ENERGY_MAP = "energy_map"

    fun measurements(turbineId: Long) = "turbines/$turbineId"
}

// Граф навігації від авторизації до меню, а звідти до моніторингу, турбін і вимірювань,
// прогнозу, сесії, діагностики та налаштувань
@Composable
fun WindAppNavigation() {
    val navController = rememberNavController()

    // Сесія відновлюється з токена в SharedPreferences, тому з дійсним токеном
    // користувач одразу потрапляє в меню без повторного входу
    // Стартовий екран запам'ятовуємо один раз, щоб зміна сесії не перебудовувала граф
    val startDestination = remember { if (SessionManager.isLoggedIn) Routes.MENU else Routes.AUTH }

    // Щосекунди перевіряємо, чи не сплив термін дії токена, поки сесія активна
    val session = SessionManager.session
    LaunchedEffect(session?.tokenId) {
        while (session != null) {
            SessionManager.checkExpiry()
            delay(1_000)
        }
    }

    // Загальний діалог виходу, коли токен прострочений або сервер його відхилив
    SessionManager.forcedLogoutReason?.let { reason ->
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(Icons.Filled.Lock, null) },
            title = { Text("Сесію завершено") },
            text = { Text(reason) },
            confirmButton = {
                TextButton(onClick = {
                    SessionManager.acknowledgeForcedLogout()
                    navController.navigate(Routes.AUTH) {
                        popUpTo(navController.graph.id) { inclusive = true }
                    }
                }) { Text("Увійти знову") }
            }
        )
    }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(Routes.AUTH) {
            AuthScreen(
                onLoginSuccess = { navController.openMenuClearingAuth() },
                onNavigateToRegister = { navController.navigate(Routes.REGISTER) }
            )
        }

        composable(Routes.REGISTER) {
            RegisterScreen(
                onRegisterSuccess = { navController.openMenuClearingAuth() },
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.MENU) {
            MainMenuScreen(
                onOpenMonitoring = { navController.navigate(Routes.MONITORING) },
                onOpenTurbines = { navController.navigate(Routes.TURBINES) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onLogoutClick = { navController.logout() },
                onOpenForecast = { navController.navigate(Routes.FORECAST) },
                onOpenSession = { navController.navigate(Routes.SESSION) },
                onOpenDiagnostics = { navController.navigate(Routes.DIAGNOSTICS) },
                onOpenTelemetry = { navController.navigate(Routes.TELEMETRY) },
                onOpenMap = { navController.navigate(Routes.ENERGY_MAP) }
            )
        }

        composable(Routes.TELEMETRY) {
            AccessGuard(Permission.VIEW_DATA, onBack = { navController.popBackStack() }) {
                LiveTelemetryScreen(onNavigateBack = { navController.popBackStack() })
            }
        }

        // З карти можна перейти до журналу турбіни або до прогнозу станції
        composable(Routes.ENERGY_MAP) {
            AccessGuard(Permission.VIEW_DATA, onBack = { navController.popBackStack() }) {
                EnergyMapScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onOpenTurbine = { id -> navController.navigate(Routes.measurements(id)) },
                    onOpenForecast = { navController.navigate(Routes.FORECAST) }
                )
            }
        }

        composable(Routes.FORECAST) {
            AccessGuard(Permission.VIEW_DATA, onBack = { navController.popBackStack() }) {
                ForecastScreen(onNavigateBack = { navController.popBackStack() })
            }
        }

        composable(Routes.SESSION) {
            SessionScreen(onNavigateBack = { navController.popBackStack() })
        }

        composable(Routes.DIAGNOSTICS) {
            AccessGuard(Permission.VIEW_DIAGNOSTICS, onBack = { navController.popBackStack() }) {
                DiagnosticsScreen(onNavigateBack = { navController.popBackStack() })
            }
        }

        composable(Routes.MONITORING) {
            WindApp(
                onLogoutClick = { navController.logout() },
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(onNavigateBack = { navController.popBackStack() })
        }

        // База даних турбін, на планшеті список і деталі поруч
        composable(Routes.TURBINES) {
            TurbinesScreen(
                onOpenTurbine = { id -> navController.navigate(Routes.measurements(id)) },
                onNavigateBack = { navController.popBackStack() }
            )
        }

        // Журнал вимірювань окремим екраном для телефона
        composable(
            route = Routes.MEASUREMENTS,
            arguments = listOf(navArgument("turbineId") { type = NavType.LongType })
        ) { backStackEntry ->
            val turbineId = backStackEntry.arguments?.getLong("turbineId") ?: return@composable
            MeasurementsScreen(
                turbineId = turbineId,
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}

// Переходимо в меню і прибираємо екрани входу та реєстрації з історії
private fun NavHostController.openMenuClearingAuth() {
    navigate(Routes.MENU) {
        popUpTo(Routes.AUTH) { inclusive = true }
    }
}

// Під час виходу завершуємо сесію і повністю очищаємо стек навігації
private fun NavHostController.logout() {
    SessionManager.logout()
    navigate(Routes.AUTH) {
        popUpTo(graph.id) { inclusive = true }
    }
}

@Preview(showBackground = true, name = "Wind App Preview")
@Composable
fun WindAppPreview() {
    WindspeedmonitoringTheme {
        WindApp()
    }
}