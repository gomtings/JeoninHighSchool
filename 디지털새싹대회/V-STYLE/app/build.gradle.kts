import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
  localProperties.load(localPropertiesFile.inputStream())
}

// 서버 폴더 주소. 기본값을 바꾸려면 local.properties에 MODELS_BASE_URL, CONFIG_BASE_URL을 넣는다 (끝의 /는 없어도 된다).
fun baseUrl(key: String, default: String): String =
  (localProperties.getProperty(key)?.trim() ?: default).let { if (it.endsWith("/")) it else "$it/" }

// Models: Gemma, CLIP, 옷 인식 모델 파일을 올리는 폴더. Config: 리소스 목록(resources.json)과 코디 규칙 표를 올리는 폴더.
// 어떤 파일을 받을지는 Config의 resources.json이 정한다. 목록에 url이 없는 파일은 이 폴더 + 파일 이름에서 받는다.
val modelsBaseUrl = baseUrl("MODELS_BASE_URL", "https://files.solimatics.co.kr/Jeonin_School/jeonin_vstyle/Models/")
val configBaseUrl = baseUrl("CONFIG_BASE_URL", "https://files.solimatics.co.kr/Jeonin_School/jeonin_vstyle/Config/")

// 커뮤니티 서버 주소(server/api.php가 있는 폴더). 비워 두면 서버 없이 앱 안의 샘플 피드로 동작한다. local.properties에 COMMUNITY_BASE_URL로 지정한다.
val communityBaseUrl = (localProperties.getProperty("COMMUNITY_BASE_URL")?.trim() ?: "")
  .let { if (it.isEmpty() || it.endsWith("/")) it else "$it/" }


android {
  namespace = "com.jeoninhighschool.vstyle"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.jeoninhighschool.vstyle"
    minSdk = 26
    targetSdk = 35

    versionCode  = 261203001
    versionName  = "26.12.03"
    buildConfigField("String", "MODELS_BASE_URL", "\"$modelsBaseUrl\"")
    buildConfigField("String", "CONFIG_BASE_URL", "\"$configBaseUrl\"")
    buildConfigField("String", "COMMUNITY_BASE_URL", "\"$communityBaseUrl\"")

    ndk {
      abiFilters += listOf("arm64-v8a")
    }
  }

  // 서명 키. local.properties에 KEYSTORE_FILE, RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS, RELEASE_KEY_PASSWORD를 넣고 실제 파일이 존재하면 debug/release 모두 그 키로 서명한다.
  // KEYSTORE_FILE이 없거나 파일이 존재하지 않으면 기본 debug 키를 쓴다.
  val keystorePath = localProperties.getProperty("KEYSTORE_FILE")?.trim().orEmpty()
  val keystoreFile = if (keystorePath.isNotEmpty()) file(keystorePath) else null
  val hasKeystore = keystoreFile != null && keystoreFile.exists()

  if (hasKeystore) {
    signingConfigs {
      create("shared") {
        storeFile = keystoreFile
        storePassword = localProperties.getProperty("RELEASE_STORE_PASSWORD")?.trim()
        keyAlias = localProperties.getProperty("RELEASE_KEY_ALIAS")?.trim()
        keyPassword = localProperties.getProperty("RELEASE_KEY_PASSWORD")?.trim()
      }
    }
  }

  buildTypes {
    debug {
      if (hasKeystore) signingConfig = signingConfigs.getByName("shared")
    }
    release {
      if (hasKeystore) signingConfig = signingConfigs.getByName("shared")
      isMinifyEnabled = true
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
    buildConfig = true
    shaders = false
  }

  packaging {
    jniLibs {
      // app은 arm64-v8a만 패키징하지만 MergeNativeLibs가 먼저 x86을 병합할 때
      // sherpa-onnx AAR의 x86/libonnxruntime.so가 onnxruntime-android와 충돌한다.
      excludes += "lib/x86/libonnxruntime.so"
    }
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }

  androidResources {
    noCompress += listOf("litertlm", "task", "bin", "onnx")
  }
}

kotlin {
  jvmToolchain(17)
}

// Room 스키마를 JSON으로 내보내 마이그레이션 변경 이력을 남긴다
ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  // CameraX
  implementation(libs.camerax.core)
  implementation(libs.camerax.camera2)
  implementation(libs.camerax.lifecycle)
  implementation(libs.camerax.view)

  // On-Device AI (ONNX Runtime, Sherpa-ONNX, ML Kit & LiteRT-LM)
  implementation(libs.onnxruntime.android)
  implementation(libs.sherpa.onnx) {
    artifact {
      type = "aar"
    }
  }
  implementation(libs.mlkit.text.recognition)
  implementation(libs.mlkit.text.recognition.korean)
  implementation(libs.mlkit.genai.prompt)
  implementation(libs.litertlm.android)

  // 코디 규칙 표(fashion_rules.json) 읽기
  implementation(libs.kotlinx.serialization.json)

  // QR 코드 생성 및 카메라 스캔
  implementation(libs.zxing.core)

  // Room Database
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)

  // Permissions
  implementation(libs.accompanist.permissions)

  // 설치 ID를 앱을 지웠다 다시 깔아도 남기기 (Block Store)
  implementation(libs.play.services.blockstore)
}
