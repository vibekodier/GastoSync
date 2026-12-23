import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use(::load)
    }
}

fun String.asBuildConfigString(): String = buildString {
    append('"')
    for (ch in this@asBuildConfigString) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(ch)
        }
    }
    append('"')
}

val defaultBackendUrl = localProps.getProperty("BACKEND_URL", "").trim().trimEnd('/')
val defaultApiKey = localProps.getProperty("API_KEY", "").trim()
val defaultEmailBackfillUrl = localProps.getProperty("EMAIL_BACKFILL_URL", "").trim()
val defaultEmailBackfillSecret = localProps.getProperty("EMAIL_BACKFILL_SECRET", "").trim()

android {
    namespace = "com.expensetracker"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.expensetracker"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("String", "BACKEND_URL", defaultBackendUrl.asBuildConfigString())
        buildConfigField("String", "API_KEY", defaultApiKey.asBuildConfigString())
        buildConfigField("String", "EMAIL_BACKFILL_URL", defaultEmailBackfillUrl.asBuildConfigString())
        buildConfigField("String", "EMAIL_BACKFILL_SECRET", defaultEmailBackfillSecret.asBuildConfigString())
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.okhttp)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
