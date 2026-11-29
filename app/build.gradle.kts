import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildDate: String = SimpleDateFormat("dd/MM/yyyy HH:mm").apply {
    timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
}.format(Date())

android {
    namespace = "com.willian.netbloq"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.willian.netbloq"
        minSdk = 29
        targetSdk = 34
        versionCode = maxOf(1, (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt())
        versionName = "1.0.0"
        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
    }

    // Assinatura fixa: mantém a mesma assinatura em todo build, permitindo atualizar por cima.
    signingConfigs {
        create("fixa") {
            storeFile = file("netbloq.jks")
            storePassword = "netbloq2026"
            keyAlias = "netbloq"
            keyPassword = "netbloq2026"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("fixa")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("fixa")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += "META-INF/versions/**"
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
}
