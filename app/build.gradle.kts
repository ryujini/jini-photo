import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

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
        versionCode = 3
        versionName = "1.1.1"

        resValue("string", "app_name", "지니포토")

        // 폰(arm)에서만 도는 앱입니다. 에뮬레이터용 x86 라이브러리까지 넣으면 APK 가 두 배가 됩니다.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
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

    // v1.1.1: 온디바이스 AI 모델 두 개를 APK 안에 넣습니다.
    //   assets/models/animeganv2_hayao_256.tflite  (캐리커처, 4.2MB)
    //   assets/models/migan_512_places2.tflite     (지우개, 15.6MB)
    // 압축하지 않아야 Interpreter 가 파일을 그대로 매핑해 열 수 있어 시작이 빠릅니다.
    androidResources {
        noCompress += "tflite"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // MainActivity 탭 전환(원본 복원)을 Robolectric 으로 실제 화면에서 검증합니다.
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric 이 임시 파일·의존성 jar 를 쓸 수 있는 확실한 위치를 지정합니다.
            val tmp = layout.buildDirectory.dir("test-tmp").get().asFile.apply { mkdirs() }
            it.systemProperty("java.io.tmpdir", tmp.absolutePath)
            it.systemProperty("user.home", tmp.absolutePath)
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        // ML Kit·TFLite 네이티브 라이브러리를 압축해 내려받는 크기를 줄입니다(설치할 때 풀립니다).
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // GitHub 릴리스 응답(JSON) 해석
    implementation("com.google.code.gson:gson:2.10.1")

    // 온디바이스 AI 추론 (캐리커처 AnimeGANv2 · 지우개 MI-GAN / LaMa)
    implementation("org.tensorflow:tensorflow-lite:2.16.1")

    // 인물 보정: 인물·배경 분리 + 얼굴 잡티 + 포즈 기반 슬림
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.mlkit:pose-detection:18.0.0-beta5")

    // 온디바이스 글자 인식 (한국어 + 라틴 문자)
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation("androidx.test:core-ktx:1.5.0")
    // .tflite 파일이 진짜 TFLite flatbuffer 인지(입출력 모양까지) 단위 테스트에서 읽습니다.
    testImplementation("org.tensorflow:tensorflow-lite-metadata:0.1.0-rc2")
}

// 이 빌드 환경은 프로세스/스레드 수 제한이 낮아 테스트 JVM 도 작게 띄웁니다.
tasks.withType<Test>().configureEach {
    maxHeapSize = "1024m"
    maxParallelForks = 1
    jvmArgs("-XX:ActiveProcessorCount=1", "-Xss512k", "-Dfile.encoding=UTF-8")
}

// CI 는 서명 키스토어 경로(SIGNING_KEY_FILE)를 모든 스텝에 넘기지만 alias·비밀번호는 서명 스텝에만 넘깁니다.
// 그래서 단위 테스트 스텝에서는 alias 가 비어 있습니다. 릴리스 빌드를 실제로 돌릴 때만 alias 를 요구합니다.
gradle.taskGraph.whenReady {
    if (hasSigningKey && signingAlias.isNullOrBlank() && allTasks.any { it.name.contains("Release") }) {
        throw GradleException("SIGNING_ALIAS secret 이 필요합니다")
    }
}
