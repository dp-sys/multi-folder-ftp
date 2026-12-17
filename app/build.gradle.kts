plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseRequested = gradle.startParameter.taskNames.any { task ->
    task.substringAfterLast(":").lowercase() in setOf(
        "build",
        "assemble",
        "bundle",
        "assemblerelease",
        "bundlerelease",
        "packagerelease"
    )
}
val keystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val keystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val keyAliasValue = System.getenv("ANDROID_KEY_ALIAS")
val keyPasswordValue = System.getenv("ANDROID_KEY_PASSWORD")
val missingSigningValues = listOf(
    "ANDROID_KEYSTORE_PATH" to keystorePath,
    "ANDROID_KEYSTORE_PASSWORD" to keystorePassword,
    "ANDROID_KEY_ALIAS" to keyAliasValue,
    "ANDROID_KEY_PASSWORD" to keyPasswordValue
).filter { it.second.isNullOrBlank() }

if (releaseRequested && missingSigningValues.isNotEmpty()) {
    throw GradleException(
        "Release signing secrets are required: ${missingSigningValues.joinToString { it.first }}"
    )
}

android {
    namespace = "io.github.dp_sys.multifolderftp"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.dp_sys.multifolderftp"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("ciVersionCode").orNull?.toIntOrNull() ?: 1
        versionName = providers.gradleProperty("releaseVersion").orNull ?: "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
            }
            storePassword = keystorePassword
            keyAlias = keyAliasValue
            keyPassword = keyPasswordValue
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/DEPENDENCIES"
        }
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity:1.10.1")
    implementation("org.apache.ftpserver:ftpserver-core:1.2.0")
    implementation("org.slf4j:slf4j-android:1.7.36")
    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
}
