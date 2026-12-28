plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Pulls a real, always-increasing build number (and the commit it came from) straight
// from git, so the version shown on the phone always tells you which build is actually
// installed instead of a number that never changes.
fun runGit(vararg args: String): String {
    return try {
        val process = ProcessBuilder(listOf("git") + args)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        process.waitFor()
        output
    } catch (e: Exception) {
        ""
    }
}

val gitCommitCount = runGit("rev-list", "--count", "HEAD").toIntOrNull() ?: 2
val gitShortSha = runGit("rev-parse", "--short", "HEAD").ifBlank { "dev" }

android {
    namespace = "com.flipdeck.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.flipdeck.home"
        minSdk = 26
        targetSdk = 34
        versionCode = gitCommitCount
        versionName = "v$gitCommitCount-$gitShortSha"
    }
    buildFeatures {
        buildConfig = true
    }
    signingConfigs {
        getByName("debug") {
            storeFile = file("flipdeck.keystore")
            storePassword = "flipdeck123"
            keyAlias = "flipdeck"
            keyPassword = "flipdeck123"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
}
