plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// arm64 の CPU 命令セット。端末が i8mm 非対応なら起動時に落ちるので、
// その場合は -PggmlArmArch=armv8.2-a+dotprod または空文字（既定の armv8-a）でビルドし直す。
val ggmlArmArch: String = (project.findProperty("ggmlArmArch") as String?) ?: "armv8.2-a+dotprod+i8mm"

// 対象 ABI。例: -PabiFilters=arm64-v8a（カンマ区切り）。既定は実機とエミュレーターの両方。
val abiList: List<String> = ((project.findProperty("abiFilters") as String?) ?: "arm64-v8a,x86_64")
    .split(",").map { it.trim() }.filter { it.isNotEmpty() }

// APK を見分けられるよう versionName の末尾に命令セットを付ける
val isaSuffix: String = when {
    ggmlArmArch.contains("i8mm") -> "-i8mm"
    ggmlArmArch.contains("dotprod") -> "-dotprod"
    else -> ""
}

android {
    namespace = "app.lecturetranscriber"
    compileSdk = 35
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "app.lecturetranscriber"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.9.0$isaSuffix"
        buildConfigField("String", "GGML_ARM_ARCH", "\"$ggmlArmArch\"")
        resourceConfigurations += listOf("ja", "en")

        ndk {
            abiFilters += abiList
        }
        externalNativeBuild {
            cmake {
                // debug ビルドでも native は Release 最適化（-O3）にする
                arguments += listOf(
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                    "-DGGML_CPU_ARM_ARCH=$ggmlArmArch",
                    "-DCMAKE_PROJECT_TOP_LEVEL_INCLUDES=${file("src/main/cpp/transcriber.cmake").invariantSeparatorsPath}",
                )
                // CrispASR の他のターゲット（CLI など）は作らず、JNI ライブラリだけをビルドする
                targets += "transcriber_jni"
            }
        }
    }

    externalNativeBuild {
        cmake {
            // CrispASR の CMake は最上位で使う前提のため、直接それを指す（JNI 側は transcriber.cmake で足す）
            path = file("../third_party/CrispASR/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            // 圧縮して入れる（インストール時に展開される）。圧縮しないと APK が約 33MB になり、
            // スマホへ送れるファイルの上限（30MiB）を超えるため
            useLegacyPackaging = true
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // 充電中の自動要約（条件付きの定期実行）。2.10 系は compileSdk 35 で使える
    implementation("androidx.work:work-runtime-ktx:2.10.5")

    testImplementation("junit:junit:4.13.2")
    // Android の org.json はユニットテストでは空実装なので、実物を足す
    testImplementation("org.json:json:20240303")
}
