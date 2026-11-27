package com.tetiana.wind_speed_monitoring.di

import android.content.Context
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import com.tetiana.wind_speed_monitoring.WindApplication
import com.tetiana.wind_speed_monitoring.auth.token.AuthInterceptor
import com.tetiana.wind_speed_monitoring.auth.token.TokenStorage
import com.tetiana.wind_speed_monitoring.data.local.WindDatabase
import com.tetiana.wind_speed_monitoring.data.remote.ApiKeyProvider
import com.tetiana.wind_speed_monitoring.data.remote.RemoteWeatherDataSource
import com.tetiana.wind_speed_monitoring.data.remote.SensorDataSource
import com.tetiana.wind_speed_monitoring.data.remote.api.BackendApi
import com.tetiana.wind_speed_monitoring.data.remote.api.OpenMeteoApi
import com.tetiana.wind_speed_monitoring.data.remote.api.OpenWeatherApi
import com.tetiana.wind_speed_monitoring.data.remote.mock.MockBackendInterceptor
import com.tetiana.wind_speed_monitoring.data.repository.AuthRepository
import com.tetiana.wind_speed_monitoring.data.repository.WeatherRepository
import com.tetiana.wind_speed_monitoring.data.repository.WindDataRepository
import com.tetiana.wind_speed_monitoring.data.telemetry.TelemetryHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.tetiana.wind_speed_monitoring.network.ConnectivityObserver
import com.tetiana.wind_speed_monitoring.network.FaultInjector
import com.tetiana.wind_speed_monitoring.network.FaultTarget
import com.tetiana.wind_speed_monitoring.network.NetworkModule
import com.tetiana.wind_speed_monitoring.network.error.ErrorHandler
import com.tetiana.wind_speed_monitoring.network.error.ErrorLogger
import com.tetiana.wind_speed_monitoring.network.interceptor.ApiKeyInterceptor
import com.tetiana.wind_speed_monitoring.network.interceptor.ConnectivityInterceptor
import com.tetiana.wind_speed_monitoring.network.interceptor.FaultInjectionInterceptor
import com.tetiana.wind_speed_monitoring.network.interceptor.SafeLoggingInterceptor

// Залежності створюються вручну, без окремих бібліотек
// ViewModel не створює репозиторій сама, а отримує його ззовні,
// тому її легко тестувати з фейковим репозиторієм, а інтерфейс нічого не знає про Room, Retrofit чи OkHttp
// ViewModel звертаються до трьох репозиторіїв
// WindDataRepository працює з Room, анемометром і кешем його показань
// WeatherRepository бере погоду з OpenWeatherMap та Open-Meteo і кешує її в пам'яті та в Room
// AuthRepository ходить через Retrofit до тестового сервера
// Усі вони передають помилки в ErrorHandler, а той записує їх у файл і Logcat через ErrorLogger
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    // База відкривається лише при першому зверненні, а не при старті застосунку
    private val database: WindDatabase by lazy { WindDatabase.getInstance(appContext) }
    private val sensorDataSource: SensorDataSource by lazy { SensorDataSource() }

    val windRepository: WindDataRepository by lazy {
        WindDataRepository(database = database, sensorDataSource = sensorDataSource)
    }

    // Обробка помилок

    val connectivityObserver: ConnectivityObserver by lazy { ConnectivityObserver(appContext) }
    val faultInjector: FaultInjector by lazy { FaultInjector() }
    val errorLogger: ErrorLogger by lazy { ErrorLogger(appContext.filesDir) }
    val errorHandler: ErrorHandler by lazy { ErrorHandler(errorLogger, connectivityObserver) }

    // Погодні API

    val apiKeyProvider: ApiKeyProvider by lazy { ApiKeyProvider(appContext) }

    // Порядок важливий, спершу перевірка мережі, потім ключ, логування і імітація збоїв
    private val openWeatherApi: OpenWeatherApi by lazy {
        val client = NetworkModule.okHttpClient(
            listOf(
                ConnectivityInterceptor(connectivityObserver),
                ApiKeyInterceptor { apiKeyProvider.openWeatherKey },
                SafeLoggingInterceptor("OpenWeatherMap"),
                FaultInjectionInterceptor(faultInjector, FaultTarget.WEATHER)
            )
        )
        NetworkModule.createApi(NetworkModule.OPEN_WEATHER_BASE_URL, client, OpenWeatherApi::class.java)
    }

    private val openMeteoApi: OpenMeteoApi by lazy {
        val client = NetworkModule.okHttpClient(
            listOf(
                ConnectivityInterceptor(connectivityObserver),
                SafeLoggingInterceptor("Open-Meteo"),
                FaultInjectionInterceptor(faultInjector, FaultTarget.WEATHER)
            )
        )
        NetworkModule.createApi(NetworkModule.OPEN_METEO_BASE_URL, client, OpenMeteoApi::class.java)
    }

    val weatherRepository: WeatherRepository by lazy {
        WeatherRepository(
            remote = RemoteWeatherDataSource(openWeatherApi, openMeteoApi, apiKeyProvider),
            cacheDao = database.weatherCacheDao(),
            farmDao = database.farmDao(),
            turbineDao = database.turbineDao(),
            errorHandler = errorHandler,
            gson = NetworkModule.gson
        )
    }

    // Автентифікація

    val tokenStorage: TokenStorage by lazy { TokenStorage(appContext) }

    // AuthInterceptor стоїть перед логуванням і сервером, тому сервер бачить заголовок Authorization
    private val backendApi: BackendApi by lazy {
        val client = NetworkModule.okHttpClient(
            listOf(
                ConnectivityInterceptor(connectivityObserver),
                AuthInterceptor(tokenStorage),
                SafeLoggingInterceptor("Backend"),
                FaultInjectionInterceptor(faultInjector, FaultTarget.BACKEND),
                MockBackendInterceptor(NetworkModule.gson)
            )
        )
        NetworkModule.createApi(NetworkModule.BACKEND_BASE_URL, client, BackendApi::class.java)
    }

    val authRepository: AuthRepository by lazy { AuthRepository(backendApi, errorHandler) }

    // Жива телеметрія
    // Гарячі потоки живуть в області застосунку, тому екран телеметрії і карта
    // користуються тими самими даними і не запускають датчики двічі
    private val telemetryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val telemetryHub: TelemetryHub by lazy {
        TelemetryHub(
            scope = telemetryScope,
            farms = database.farmDao().observeAll(),
            turbines = database.turbineDao().observeAll(),
            forecastProvider = { farmId -> weatherRepository.cachedWeather(farmId) }
        )
    }
}

// Доступ до контейнера з фабрики ViewModel
fun CreationExtras.windApplication(): WindApplication = this[APPLICATION_KEY] as WindApplication
