import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val devPropsFile = rootProject.file("developer_setting.properties")
val devProps = Properties()
if (devPropsFile.exists()) {
    devPropsFile.inputStream().use { devProps.load(it) }
}
val cfgAppName = devProps.getProperty("APK_NAME", "ACGBOOST").trim()
val cfgDevCredit = devProps.getProperty("DEVELOPER_CREDIT", "Thanks To : KepinUajaBro").trim()
val cfgAppId = devProps.getProperty("APPLICATION_ID", "com.acgboost.app").trim()

tasks.register("syncDeveloperLogo") {
    doLast {
        val srcLogo = rootProject.file("image/app_logo.jpg")
        if (srcLogo.exists()) {
            srcLogo.copyTo(file("src/main/res/drawable/app_logo.jpg"), overwrite = true)
            srcLogo.copyTo(file("src/main/res/mipmap-xxxhdpi/ic_launcher.jpg"), overwrite = true)
            srcLogo.copyTo(file("src/main/res/mipmap-xxxhdpi/ic_launcher_round.jpg"), overwrite = true)
        }
    }
}

tasks.named("preBuild") {
    dependsOn("syncDeveloperLogo")
}

android {
    namespace = "com.acgboost.app"
    compileSdk = 35

    defaultConfig {
        applicationId = cfgAppId
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "2.0.0"

        resValue("string", "app_name", cfgAppName)
        resValue("string", "developer_credit", cfgDevCredit)
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
}
