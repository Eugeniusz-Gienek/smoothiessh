plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.eugeniusz_gienek.smoothiessh"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.github.eugeniusz_gienek.smoothiessh"
        minSdk = 26
        targetSdk = 36
        versionCode = 13
        versionName = "1.4.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            System.getenv("SMOOTHIESSH_STORE_FILE")?.let {
                storeFile = file(it)
                storePassword = System.getenv("SMOOTHIESSH_STORE_PASSWORD")
                keyAlias = System.getenv("SMOOTHIESSH_KEY_ALIAS")
                keyPassword = System.getenv("SMOOTHIESSH_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (System.getenv("SMOOTHIESSH_STORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            vcsInfo.include = false
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        // What JuiceSSH speaks with its plugins
        aidl = true
        buildConfig = true
        compose = true
    }

    packaging {
        jniLibs {
            // Some of them are programs. Android has to unpack them, or there would be no file to start
            useLegacyPackaging = true
            keepDebugSymbols += setOf("**/libpty.so", "**/libbusybox.so", "**/libnano.so", "**/libmosh-client.so", "**/libjni_cb_term.so")
            // termlib brings one, too. The one with the fix is taken, native/termlib.patch
            pickFirsts += "**/libjni_cb_term.so"
        }
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/versions/9/OSGI-INF/**")
    }

    lint {
        // One says that there's a new version of something, nearly every day. The other one is about Android 11 and older
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "DataExtractionRules")
    }

    // Encrypted with a key of Google's, nobody else can read it
    dependenciesInfo {
        includeInApk = false
    }
}

// The Kotlin half of the terminal and the native one have to be equally old
check("termlib=${libs.versions.termlib.get()}" in rootProject.file("native/build.sh").readLines()) { "Another version of termlib than in native/build.sh" }

dependencies {
    coreLibraryDesugaring(libs.desugar)
    implementation(libs.sshlib)
    // It's part of sshlib anyway. The cipher for backups needs no protobuf
    implementation(libs.tink) { exclude(group = "com.google.protobuf") }
    implementation(libs.termlib)
    implementation(libs.coroutines)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
