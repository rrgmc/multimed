import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    // Writes the licenses of all libraries into res/raw, for the Licenses screen (release builds only).
    alias(libs.plugins.oss.licenses)
}

// The version comes from the release tag (CI passes -PappVersion=X.Y.Z); never edit it here.
val appVersion = (findProperty("appVersion") as String?) ?: "0.0.0"
val (vMajor, vMinor, vPatch) = appVersion.substringBefore('-').split('.').map { it.toInt() }

// Release signing. CI sets SIGNING_* from the release environment's secrets. Local builds read
// keystore.properties (gitignored): storeFile, storePasswordFile (a file holding the password,
// also used as the key password unless keyPasswordFile is set) and keyAlias.
val localSigning = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

fun readSecretFile(path: String?): String? =
    path?.let { file(it).readText().removePrefix(Char(0xFEFF).toString()).trim() } // strip a UTF-8 BOM

val signingStoreFile: String? =
    System.getenv("SIGNING_STORE_FILE")?.takeIf { it.isNotBlank() } ?: localSigning.getProperty("storeFile")
val signingStorePassword: String? =
    System.getenv("SIGNING_STORE_PASSWORD") ?: readSecretFile(localSigning.getProperty("storePasswordFile"))
val signingKeyAlias: String? = System.getenv("SIGNING_KEY_ALIAS") ?: localSigning.getProperty("keyAlias")
val signingKeyPassword: String? = System.getenv("SIGNING_KEY_PASSWORD")
    ?: readSecretFile(localSigning.getProperty("keyPasswordFile"))
    ?: signingStorePassword

android {
    namespace = "com.rangelreale.multimed"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rangelreale.multimed"
        minSdk = 31
        targetSdk = 36
        versionName = appVersion
        versionCode = (vMajor * 10_000 + vMinor * 100 + vPatch).coerceAtLeast(1)
    }

    signingConfigs {
        if (signingStoreFile != null) {
            create("release") {
                storeFile = file(signingStoreFile)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    androidResources {
        // The app's languages (keep in step with res/xml/locales_config.xml); drops the
        // libraries' other translations so the whole UI shares one language.
        localeFilters += listOf("en", "pt-rBR")
    }
    bundle {
        // The in-app language picker needs every language installed, not only the phone's.
        language { enableSplit = false }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    lint {
        warningsAsErrors = true
        abortOnError = true
        disable += setOf("OldTargetApi", "GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
