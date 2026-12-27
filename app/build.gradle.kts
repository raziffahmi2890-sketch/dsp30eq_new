import java.io.File
import java.security.SecureRandom
import java.util.UUID

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

data class ReleaseSigning(
    val storeFile: File,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String
)

fun createTemporaryCiSigning(): ReleaseSigning {
    val password = ByteArray(32).also { SecureRandom().nextBytes(it) }
        .joinToString("") { "%02x".format(it) }
    val keystore = File(System.getProperty("java.io.tmpdir"), "rafadsp-ci-${UUID.randomUUID()}.p12")
    val keytool = File(System.getProperty("java.home"), "bin/keytool").let { candidate ->
        if (candidate.isFile) candidate.absolutePath else "keytool"
    }
    val process = ProcessBuilder(
        keytool, "-genkeypair", "-v",
        "-keystore", keystore.absolutePath,
        "-storetype", "PKCS12",
        "-storepass:env", "RAFA_CI_SIGNING_PASS",
        "-keypass:env", "RAFA_CI_SIGNING_PASS",
        "-alias", "release",
        "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
        "-dname", "CN=RafaDSP CI,O=RafaDSP,C=ID",
        "-noprompt"
    ).apply {
        environment()["RAFA_CI_SIGNING_PASS"] = password
        redirectErrorStream(true)
    }.start()
    val output = process.inputStream.bufferedReader().readText()
    if (process.waitFor() != 0) {
        keystore.delete()
        throw GradleException("Gagal membuat keystore sementara CI:\n$output")
    }
    Runtime.getRuntime().addShutdownHook(Thread { keystore.delete() })
    return ReleaseSigning(keystore, password, "release", password)
}

val releaseSigning: ReleaseSigning? = run {
    val keystorePath = System.getenv("RAFA_RELEASE_KEYSTORE")
    val storePassword = System.getenv("RAFA_RELEASE_STORE_PASSWORD")
    val keyAlias = System.getenv("RAFA_RELEASE_KEY_ALIAS")
    val keyPassword = System.getenv("RAFA_RELEASE_KEY_PASSWORD")
    when {
        !keystorePath.isNullOrBlank() && !storePassword.isNullOrBlank() &&
            !keyAlias.isNullOrBlank() && !keyPassword.isNullOrBlank() ->
            ReleaseSigning(File(keystorePath), storePassword, keyAlias, keyPassword)
        System.getenv("CI") == "true" -> createTemporaryCiSigning()
        else -> null
    }
}

android {
    namespace = "com.rafa.audiodsp"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.rafa.audiodsp"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("ciRelease") {
                storeFile = releaseSigning.storeFile
                storePassword = releaseSigning.storePassword
                keyAlias = releaseSigning.keyAlias
                keyPassword = releaseSigning.keyPassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            if (releaseSigning != null) {
                signingConfig = signingConfigs.getByName("ciRelease")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.11"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    applicationVariants.all {
        if (buildType.name == "release") {
            outputs.all {
                (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl)
                    .outputFileName = "app-release.apk"
            }
        }
    }
}

dependencies {
    // Compose BOM
    val composeBom = platform("androidx.compose:compose-bom:2024.05.00")
    implementation(composeBom)
    
    // UI Libraries
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    
    // Lifecycle & Navigation
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.1")
    
    // Debugging UI
    debugImplementation("androidx.compose.ui:ui-tooling")
}
