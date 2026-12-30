import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// La URI de Mongo vive en local.properties (fuera de git) y entra al APK como BuildConfig.MONGO_URI.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "io.github.missingus3r.alphasavings"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.missingus3r.alphasavings"
        minSdk = 29
        targetSdk = 35
        versionCode = 33
        versionName = "0.15.0"
        ndk {
            abiFilters += "arm64-v8a"
            if (project.hasProperty("emu")) abiFilters += listOf("x86", "x86_64")
        }
        // `-PnoMongo` compila sin URI (capturas con datos de ejemplo, sin tocar ninguna base).
        val uri = if (project.hasProperty("noMongo")) "" else localProps.getProperty("MONGO_URI", "")
        buildConfigField("String", "MONGO_URI", quoted(uri))
        // Quién compiló el APK: lo completa el script de build de cada agente (APP_BUILT_BY=Friday).
        buildConfigField("String", "BUILT_BY", quoted(System.getenv("APP_BUILT_BY") ?: ""))
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // El driver de Mongo (y Netty, que trae de arrastre) duplican estos.
        resources.excludes += listOf(
            "META-INF/native-image/**",
            "META-INF/INDEX.LIST",
            "META-INF/io.netty.versions.properties",
            "META-INF/DEPENDENCIES",
        )
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.mongodb.kotlin.coroutine)
    implementation(libs.dnsjava)
    // Transporte de red del driver: el async por defecto (tlschannel) no anda en Android.
    implementation(libs.netty.handler)
    // Websockets de la pestaña Mercados (Binance y Yahoo).
    implementation(libs.okhttp)

    testImplementation(libs.junit)
}
