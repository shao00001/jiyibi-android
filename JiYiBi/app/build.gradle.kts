plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "com.jiyibi.app"
  compileSdk = 37
  compileSdkMinor = 2
  defaultConfig {
    applicationId = "com.jiyibi.app"
    minSdk = 26
    targetSdk = 36
    versionCode = 3
    versionName = "1.1.1"
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.material3)
  // Haze 2 · liquid glass
  implementation(libs.haze)
  implementation(libs.haze.glass)
  // Rolling odometer numerals for amounts (GitHub: morozione/compose-rolling-text)
  implementation(libs.rolling.text)
  // Shizuku: shell-level permission granting
  implementation(libs.shizuku.api)
  implementation(libs.shizuku.provider)
  // On-device OCR for WeChat's payment-success page (a Flutter/lite-app page with no accessibility text)
  implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)

  // Local unit tests
  testImplementation(libs.junit)
}
