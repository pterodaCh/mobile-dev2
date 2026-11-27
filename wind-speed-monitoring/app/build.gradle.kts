import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

// Ключі API лежать у файлі секретів у корені проєкту, і цей файл є в .gitignore
// Gradle читає ключі під час збірки і передає їх у BuildConfig та в маніфест
// Якщо файлу чи ключа немає, збірка не падає
// У проєкті є два ключі, і обидва читаються з одного файлу секретів
// Підтримуються назви файлу secret.properties та secrets.properties
val secretFile = listOf("secret.properties", "secrets.properties")
    .map { rootProject.file(it) }
    .firstOrNull { it.exists() }
val secretProperties = Properties().apply {
    secretFile?.let { file ->
        // Notepad іноді додає на початок невидимий символ BOM, через який перша назва не знаходиться
        val text = file.readText(Charsets.UTF_8).removePrefix("\uFEFF")
        load(text.reader())
    }
}

fun secretValue(names: List<String>, env: String): String =
    (names.firstNotNullOfOrNull { secretProperties.getProperty(it) } ?: System.getenv(env) ?: "")
        .trim()
        .removeSurrounding("\"")

// Ключ OpenWeatherMap для погоди
val openWeatherApiKey = secretValue(listOf("OPENWEATHER_API_KEY", "OWM_API_KEY", "WEATHER_API_KEY"), "OPENWEATHER_API_KEY")

// Ключ Google Maps SDK для карти об'єктів
val mapsApiKey = secretValue(listOf("MAPS_API_KEY", "GOOGLE_MAPS_API_KEY", "MAPS_KEY", "API_KEY"), "MAPS_API_KEY")

// Повідомлення у вікні Build, щоб одразу було видно, які ключі підхопились
val foundNames = secretProperties.stringPropertyNames()
if (openWeatherApiKey.isBlank()) {
    logger.warn("Ключ OpenWeatherMap не знайдено, погода береться з Open-Meteo (назви у файлі $foundNames)")
} else {
    logger.lifecycle("Ключ OpenWeatherMap підхоплено (${openWeatherApiKey.take(4)}...)")
}
if (mapsApiKey.isBlank()) {
    logger.warn("Ключ Google Maps не знайдено, карта буде порожньою (назви у файлі $foundNames)")
} else {
    logger.lifecycle("Ключ Google Maps підхоплено (${mapsApiKey.take(4)}...)")
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.tetiana.wind_speed_monitoring"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.tetiana.wind_speed_monitoring"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Ключ API потрапляє в згенерований клас BuildConfig і в маніфест
        buildConfigField("String", "OPENWEATHER_API_KEY", "\"$openWeatherApiKey\"")
        manifestPlaceholders["openWeatherApiKey"] = openWeatherApiKey
        buildConfigField("String", "MAPS_API_KEY", "\"$mapsApiKey\"")
        manifestPlaceholders["MAPS_API_KEY"] = mapsApiKey
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    // У unit-тестах android.util.Log повертає значення за замовчуванням замість винятку
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    buildFeatures {
        compose = true
        buildConfig = true  // потрібен, щоб ключі потрапили в BuildConfig
    }
}

// Версія JVM для Kotlin має збігатися з compileOptions (Java 11)
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)

    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")

    // Локальна база Room, код DAO генерує ksp під час збірки
    val roomVersion = libs.versions.room.get()
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Корутини
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Робота з REST API, де Retrofit описує запити, Gson розбирає JSON,
    // а OkHttp виконує запити і пропускає їх через Interceptor-и
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")

    // Карта Google Maps для Compose і геолокація через Fused Location Provider
    implementation("com.google.maps.android:maps-compose:6.12.2")
    implementation("com.google.android.gms:play-services-maps:19.0.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    // Unit-тести бізнес-логіки, токенів, повторів, прогнозу і телеметрії
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
}