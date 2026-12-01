import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// API 키는 저장소에 넣지 않습니다. 빌드할 때 환경 변수에서 읽어 BuildConfig 에 심습니다.
//   GEMINI_API_KEY=... ./gradlew :app:assembleDebug
// 앱 안의 설정 창에서 입력한 키가 있으면 그 키가 우선합니다.
val geminiApiKey: String = (System.getenv("GEMINI_API_KEY") ?: "")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

// 고정 release 서명 키. 같은 키로 계속 서명하면 새 버전을 지우지 않고 덮어 설치할 수 있습니다.
//  - SIGNING_KEY_FILE    : 미리 풀어 둔 키스토어 파일 경로 (CI 가 secret 을 base64 로 풀어 둠)
//  - SIGNING_KEYSTORE_B64: 키스토어를 base64 로 담은 secret (있으면 여기서 직접 풉니다)
// 둘 다 없으면(로컬 실험 빌드) 안드로이드 표준 debug 열쇠로 서명합니다.
val signingKeyFile: File? = run {
    val direct = System.getenv("SIGNING_KEY_FILE")?.let { File(it) }?.takeIf { it.isFile }
    if (direct != null) return@run direct
    val b64 = System.getenv("SIGNING_KEYSTORE_B64")?.trim()?.takeIf { it.isNotEmpty() } ?: return@run null
    runCatching {
        val f = File(rootProject.layout.buildDirectory.get().asFile, "signing/release.jks")
        f.parentFile?.mkdirs()
        f.writeBytes(Base64.getDecoder().decode(b64))
        f
    }.getOrNull()
}
val hasSigningKey = signingKeyFile != null
val signingAlias: String? = System.getenv("SIGNING_ALIAS") ?: System.getenv("SIGNING_KEY_ALIAS")

android {
    namespace = "com.ryujini.jiniphoto"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ryujini.jiniphoto"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0"

        buildConfigField("String", "GEMINI_API_KEY", "\"$geminiApiKey\"")
        resValue("string", "app_name", "지니포토")
    }

    signingConfigs {
        if (hasSigningKey) {
            create("release") {
                storeFile = signingKeyFile
                storePassword = System.getenv("SIGNING_STORE_PASS")
                keyAlias = signingAlias
                keyPassword = System.getenv("SIGNING_KEY_PASS")
                storeType = if (signingKeyFile!!.name.endsWith(".jks")) "JKS" else "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasSigningKey) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    buildFeatures {
        buildConfig = true
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // JSON 요청/응답 (JVM 단위 테스트에서도 그대로 돌아갑니다)
    implementation("com.google.code.gson:gson:2.10.1")

    // 온디바이스 글자 인식 (한국어 + 라틴 문자)
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    testImplementation("junit:junit:4.13.2")
}

// 이 빌드 환경은 프로세스/스레드 수 제한이 낮아 테스트 JVM 도 작게 띄웁니다.
tasks.withType<Test>().configureEach {
    maxHeapSize = "512m"
    maxParallelForks = 1
    jvmArgs("-XX:ActiveProcessorCount=1", "-Xss512k")
}

// CI 는 서명 키스토어 경로(SIGNING_KEY_FILE)를 모든 스텝에 넘기지만 alias·비밀번호는 서명 스텝에만 넘깁니다.
// 그래서 단위 테스트 스텝에서는 alias 가 비어 있습니다. 릴리스 빌드를 실제로 돌릴 때만 alias 를 요구합니다.
gradle.taskGraph.whenReady {
    if (hasSigningKey && signingAlias.isNullOrBlank() && allTasks.any { it.name.contains("Release") }) {
        throw GradleException("SIGNING_ALIAS secret 이 필요합니다")
    }
}
