import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
}

// Sumber kunci rilis (urutan): environment variable, lalu file ~/.udun/release.properties di luar
// folder proyek, lalu KUNCI STABIL app/signing/udun-release.keystore yang ikut repo.
// Kunci stabil ini WAJIB dipakai semua build (HP, laptop, GitHub Actions). Tanpa itu tiap build
// ditandatangani kunci debug yang BERBEDA-BEDA (debug keystore tiap mesin/runner beda), sehingga
// update selalu ditolak Android dengan pesan "paket ini bentrok dengan paket yang sudah ada"
// (tanda tangan APK baru tidak cocok dengan versi yang sudah terpasang).
// Password: udunrelease2026 (ganti +isi ~/.udun/release.properties kalau mau lebih tertutup).
val keystoreProps = Properties()
val externalProps = File(System.getProperty("user.home"), ".udun/release.properties")
if (externalProps.exists()) FileInputStream(externalProps).use { keystoreProps.load(it) }
System.getenv("UDUN_STORE_FILE")?.let { keystoreProps["storeFile"] = it }
System.getenv("UDUN_STORE_PASSWORD")?.let { keystoreProps["storePassword"] = it }
System.getenv("UDUN_KEY_ALIAS")?.let { keystoreProps["keyAlias"] = it }
System.getenv("UDUN_KEY_PASSWORD")?.let { keystoreProps["keyPassword"] = it }
// Kunci stabil bawaan repo: fallback terakhir SEBELUM kunci debug.
val stableKeystore = File(projectDir, "signing/udun-release.keystore")
if (stableKeystore.exists()) {
    if (keystoreProps["storeFile"] == null) keystoreProps["storeFile"] = stableKeystore.absolutePath
    if (keystoreProps["storePassword"] == null) keystoreProps["storePassword"] = "udunrelease2026"
    if (keystoreProps["keyAlias"] == null) keystoreProps["keyAlias"] = "udun"
    if (keystoreProps["keyPassword"] == null) keystoreProps["keyPassword"] = "udunrelease2026"
}

val hasValidSigningProps = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    .all { keystoreProps[it] != null }


android {
    namespace = "com.udun.github"
    compileSdk = 36

    // disable linter
    lint {
        checkReleaseBuilds = false
    }

    signingConfigs {
        if (hasValidSigningProps) {
            create("release") {
                storeFile = File(keystoreProps["storeFile"] as String)
                storePassword = keystoreProps["storePassword"] as String
                keyAlias = keystoreProps["keyAlias"] as String
                keyPassword = keystoreProps["keyPassword"] as String
            }
        }
    }

    defaultConfig {
        // ID paket BARU (v1.25): beda dari com.udun.github yang lama, jadi APK ini bisa
        // diinstal BERDAMPINGAN dengan aplikasi lama — tidak pernah "paket bentrok" lagi
        // walau tanda tangan aplikasi lama di HP berbeda (kunci debug / build lama).
        // Kalau tidak mau dua app sekaligus: uninstall yang lama dulu, lalu pasang ini.
        applicationId = "com.udun.github"
        minSdk = 26
        targetSdk = 36
        versionCode = 36
        versionName = "1.35.0"

        externalNativeBuild {
            cmake { arguments += "-DANDROID_STL=c++_shared" }
        }
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            // Selalu pakai kunci rilis (env / ~/.udun / kunci stabil repo). Kunci debug hanya
            // cadangan kalau keystore repo terhapus, supaya APK tetap bisa diinstall.
            signingConfig = if (hasValidSigningProps) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        viewBinding = true
        prefab = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        resources {
            resources.excludes.add("/META-INF/{AL2.0,LGPL2.1}")
            resources.excludes.add("META-INF/kotlinx_coroutines_core.version")

            resources.pickFirsts.add("nonJvmMain/default/linkdata/package_androidx/0_androidx.knm")
            resources.pickFirsts.add("nonJvmMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("nonJvmMain/default/linkdata/module")

            resources.pickFirsts.add("nativeMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("nativeMain/default/linkdata/module")

            resources.pickFirsts.add("commonMain/default/linkdata/root_package/0_.knm")
            resources.pickFirsts.add("commonMain/default/linkdata/module")
            resources.pickFirsts.add("commonMain/default/linkdata/package_androidx/0_androidx.knm")

            resources.pickFirsts.add("META-INF/kotlin-project-structure-metadata.json")

            resources.merges.add("commonMain/default/manifest")
            resources.merges.add("nonJvmMain/default/manifest")
            resources.merges.add("nativeMain/default/manifest")
        }
    }

    configurations.all {
        resolutionStrategy {
            // Proyek ini sekarang JAVA MURNI (semua .kt sudah dikonversi ke .java, tanpa plugin Kotlin).
            // Force versi AndroidX supaya semua dependensi pakai versi yang cocok dengan yang dipakai app.
            force("androidx.collection:collection:1.4.2")
            force("androidx.annotation:annotation:1.8.1")
            force("androidx.core:core-ktx:1.8.0")
            force("androidx.lifecycle:lifecycle-runtime-ktx:2.3.1")
            force("androidx.collection:collection-ktx:1.4.2")
        }
    }
}

tasks.withType<JavaCompile> {
    options.compilerArgs.add("-Xlint:deprecation")
}

dependencies {
    implementation(libs.androidx.startup.runtime)
    implementation(libs.androidx.interpolator)
    implementation(libs.android.material)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.okhttp)
    implementation(files("libs/discord_partner_sdk.aar"))
    implementation("androidx.browser:browser:1.8.0")
}
