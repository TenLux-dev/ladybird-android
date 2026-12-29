plugins {
    id("com.android.application") version "8.11.0"
    id("org.jetbrains.kotlin.android") version "2.1.20"
}

android {
    namespace = "tech.tenlux.ladybird"
    compileSdk = 35
    // FIXME: Replace the NDK version to a stable one (this is r29 beta 2)
    ndkVersion = "29.0.13599879"

    defaultConfig {
        applicationId = "tech.tenlux.ladybird"
        minSdk = 30
        targetSdk = 35
        versionCode = 81
        versionName = "0.6.0"
        versionName = "0.6.0"

        // Манифест обновлений: прод по умолчанию; для тестов можно переопределить
        // -PupdateUrl=http://127.0.0.1:8099/latest.json
        val updateManifestUrl = (project.findProperty("updateUrl") as String?) ?: "https://tenlux.tech/ladybird/latest.json"
        buildConfigField("String", "UPDATE_URL", "\"$updateManifestUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++23"
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DLADYBIRD_VCPKG_TYPE=release",
                    "-DVCPKG_TARGET_ANDROID=ON",
                    // Rust-крейты (LibTextCodec/LibURL/LibUnicode/LibRegex) должны собираться
                    // под Android-триплет, иначе в линковку попадают x86_64-объекты.
                    "-DRUST_TARGET_TRIPLE=aarch64-linux-android",
                    // без -g: debug-сборка Ladybird иначе занимает десятки ГБ
                    "-DCMAKE_C_FLAGS=-g0",
                    "-DCMAKE_CXX_FLAGS=-g0",
                    // на Android-сборке vcpkg кладёт brotli под arm64 — исполнять его на хосте нельзя
                    "-DBROTLI_EXECUTABLE=/usr/bin/brotli",
                    // Android-сборка статическая: Rust-архивы попадают в несколько C++ библиотек,
                    // что даёт дубли символов при линковке. Для спайка разрешаем дубликаты.
                    "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,--allow-multiple-definition -Wl,--strip-debug",
                    "-DCMAKE_EXE_LINKER_FLAGS=-Wl,--allow-multiple-definition",
                    // Q4 V2 / rebuild 0.6: JS JIT ON (Android default is OFF; the rebuilt 0.5.4 baseline
                    // was built interpreter-only — see RECOVERY/REPLAY-Q4V2.md).
                    "-DENABLE_JS_JIT=ON"
                )
                // Адресный санитайзер — только для диагностических сборок (LB_ASAN=1).
                if (System.getenv("LB_ASAN") == "1") {
                    arguments += "-DANDROID_SANITIZE=address"
                }
            }
        }
        ndk {
            // Specifies the ABI configurations of your native
            // libraries Gradle should build and package with your app.
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildFeatures {
        // Нужен BuildConfig.IZZY_BUILD, чтобы сборка для IzzyOnDroid не показывала апдейтер.
        buildConfig = true
    }

    // Два варианта поставки: обычный (со своим апдейтером) и izzy (обновления приходят из
    // репозитория F-Droid, поэтому встроенный апдейтер и разрешение на установку APK не нужны).
    flavorDimensions += "distribution"
    productFlavors {
        create("standard") {
            dimension = "distribution"
            buildConfigField("boolean", "IZZY_BUILD", "false")
        }
        create("izzy") {
            dimension = "distribution"
            versionCode = 1040
            versionNameSuffix = "-izzy"
            buildConfigField("boolean", "IZZY_BUILD", "true")
        }
    }

    sourceSets {
        getByName("main") {
            if (System.getenv("LB_ASAN") == "1") {
                // ASan-runtime нужно упаковать в APK рядом с остальными .so.
                jniLibs.srcDir("src/asan/jniLibs")
            }
        }
    }

    packaging {
        jniLibs {
            // Не пакуем leaf-библиотеки, недостижимые по DT_NEEDED от загружаемых
            // приложением .so (libLadybird и сервисов): gamepad, test, diff.
            excludes += listOf(
                "**/liblagom-diff.so",
                "**/liblagom-gamepad.so",
                "**/liblagom-test.so",
            )
            // .so сжимаем в APK: релизный файл получается в разы меньше (для скачивания),
            // установка чуть медленнее — для тестовой сборки раньше держали false.
            useLegacyPackaging = true
        }
    }

    // Релизный ключ TenLux берём из окружения (файл лежит в _private, в репозиторий не попадает):
    // export LB_KEYSTORE / LB_KEYSTORE_PASSWORD / LB_KEY_ALIAS / LB_KEY_PASSWORD.
    val releaseKeystorePath = System.getenv("LB_KEYSTORE")
    val releaseKeystorePassword = System.getenv("LB_KEYSTORE_PASSWORD")
    val releaseKeyAlias = System.getenv("LB_KEY_ALIAS") ?: "ladybird"
    val releaseKeyPassword = System.getenv("LB_KEY_PASSWORD") ?: releaseKeystorePassword
    val hasReleaseKey = releaseKeystorePath != null && releaseKeystorePassword != null &&
        file(releaseKeystorePath).exists()

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // С ключом TenLux подписываем им (так APK пойдёт в релиз), без ключа — debug-ключом,
            // чтобы сборка оставалась рабочей для тестового телефона.
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            // ASan-сборке и диагностике нужен debuggable, обычному релизу — нет.
            isDebuggable = System.getenv("LB_ASAN") == "1" || System.getenv("LB_DEBUGGABLE") == "1"
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    externalNativeBuild {
        cmake {
            path = file("../../CMakeLists.txt")
            version = "3.23.0+"
        }
    }

    buildFeatures {
        viewBinding = true
        prefab = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    // 0.6 (rebuild): стартовая Limes — 3 экрана (ViewPager2) и редактируемая сетка (RecyclerView).
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // B7: ML Kit on-device translation (ru<->en). Unbundled: language packs are downloaded
    // via Google Play services (Wi-Fi only in our UI) and then work fully offline; no cloud API/keys.
    implementation("com.google.mlkit:translate:17.0.3")
    testImplementation("junit:junit:4.13.2")
    // B6b: реальный org.json для JVM-тестов PwaManifest (в android.jar это заглушка).
    testImplementation("org.json:json:20231013")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.ext:junit-ktx:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}
