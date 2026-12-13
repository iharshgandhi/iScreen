import java.awt.Color
import javax.imageio.ImageIO

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "io.github.seancheung.airplayer"
    compileSdk = 35
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "local.iscreen.tv"
        minSdk = 26
        targetSdk = 35
        versionCode = 22
        versionName = "0.0.22"

        ndk {
            abiFilters += listOf("armeabi-v7a")
        }

        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_shared"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Locally installable production optimizations, same signing identity as earlier TV builds.
        create("tv") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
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
    }
}

tasks.withType<Zip>().configureEach {
    isReproducibleFileOrder = true
    isPreserveFileTimestamps = false
}

val checkLauncherArtwork = tasks.register("checkLauncherArtwork") {
    val square = layout.projectDirectory.file("src/main/res/drawable-nodpi/launcher.png").asFile
    val wide = layout.projectDirectory.file("src/main/res/drawable-nodpi/launcher_banner.png").asFile
    inputs.files(square, wide)
    doLast {
        fun checkArtwork(file: File, w: Int, h: Int) {
            val image = ImageIO.read(file)
            val width = image.width
            val height = image.height
            check(width * h == height * w) { "Unexpected aspect ratio for $file" }

            fun pixel(x: Int, y: Int) = Color(image.getRGB(x, y), true)
            for (y in 0 until height) {
                for (x in listOf(0, width - 1)) {
                    val c = pixel(x, y)
                    check(c.alpha == 255 &&
                        c.green > c.red + 10 && c.blue > c.red + 10 && c.blue < 160) { "Missing teal gradient at ($x,$y) in $file" }
                }
            }

            // The leaf and the silver foot must both reach the outermost 3% of the tile.
            for (edge in listOf(0, height - 1)) {
                check((0 until height * 3 / 100).any { dy ->
                    val y = if (edge == 0) dy else edge - dy
                    (width / 4 until width * 3 / 4).count { x ->
                        val c = pixel(x, y)
                        c.alpha == 255 && (c.red > 100 || c.green > 150)
                    } > width / 50
                }) { "Missing artwork near y=$edge in $file" }
            }
        }
        checkArtwork(square, 1, 1)
        checkArtwork(wide, 16, 9)
    }
}
tasks.withType<Test>().configureEach { dependsOn(checkLauncherArtwork) }

dependencies {
    implementation("com.googlecode.plist:dd-plist:1.28")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.datastore.prefs)
    implementation(libs.androidx.media)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    testImplementation("junit:junit:4.13.2")
}
