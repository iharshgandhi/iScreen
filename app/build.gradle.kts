import java.awt.image.BufferedImage
import java.awt.Color
import java.io.File
import java.security.MessageDigest
import javax.imageio.ImageIO

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val keystorePath = providers.environmentVariable("ISCREEN_KEYSTORE").orNull?.takeIf { it.isNotBlank() }
val storePasswordValue = providers.environmentVariable("ISCREEN_STORE_PASSWORD").orNull?.takeIf { it.isNotEmpty() }
val keyAliasValue = providers.environmentVariable("ISCREEN_KEY_ALIAS").orNull?.takeIf { it.isNotBlank() }
val keyPasswordValue = providers.environmentVariable("ISCREEN_KEY_PASSWORD").orNull?.takeIf { it.isNotEmpty() }
val signingVars = mapOf(
    "ISCREEN_KEYSTORE" to keystorePath,
    "ISCREEN_STORE_PASSWORD" to storePasswordValue,
    "ISCREEN_KEY_ALIAS" to keyAliasValue,
    "ISCREEN_KEY_PASSWORD" to keyPasswordValue,
)
val presentSigningVars = signingVars.filterValues { it != null }.keys
val hasAllReleaseSigning = presentSigningVars.size == signingVars.size
val hasPartialReleaseSigning = presentSigningVars.isNotEmpty() && !hasAllReleaseSigning
val requireReleaseSigning = providers.environmentVariable("ISCREEN_REQUIRE_SIGNING").orNull
    ?.equals("true", ignoreCase = true) == true

if (hasPartialReleaseSigning) {
    val missing = (signingVars.keys - presentSigningVars).sorted().joinToString(", ")
    throw GradleException("Incomplete release signing configuration. Missing environment variable(s): $missing")
}
if (requireReleaseSigning && !hasAllReleaseSigning) {
    throw GradleException(
        "ISCREEN_REQUIRE_SIGNING=true requires ISCREEN_KEYSTORE, ISCREEN_STORE_PASSWORD, ISCREEN_KEY_ALIAS, and ISCREEN_KEY_PASSWORD."
    )
}
val releaseKeystoreFile = keystorePath?.let { path ->
    val candidate = File(path)
    val resolved = if (candidate.isAbsolute) candidate else rootProject.file(path)
    if (!resolved.isFile) {
        throw GradleException("ISCREEN_KEYSTORE does not point to an existing file.")
    }
    resolved
}

android {
    namespace = "io.github.seancheung.airplayer"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.harshgandhi.iscreen"
        minSdk = 26
        targetSdk = 35
        versionCode = 23
        versionName = "0.0.23"
        testInstrumentationRunner = "android.test.InstrumentationTestRunner"

        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DANDROID_STL=c++_shared",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    signingConfigs {
        if (hasAllReleaseSigning) {
            create("release") {
                storeFile = requireNotNull(releaseKeystoreFile)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        debug {
            // Keep debug separate from store (com.harshgandhi.iscreen) and installed sideloads (local.iscreen.tv).
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Allow unsigned local verification builds when no signing credentials are provided.
            signingConfig = if (hasAllReleaseSigning) signingConfigs.getByName("release") else null
        }
        // Locally installable production optimizations, same signing identity and ID as earlier TV sideloads.
        create("tv") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    dependenciesInfo {
        includeInApk = true
        includeInBundle = true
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

androidComponents {
    onVariants(selector().withBuildType("tv")) { variant ->
        variant.applicationId.set("local.iscreen.tv")
    }
    onVariants(selector().withBuildType("release")) { variant ->
        val runtimeConfig = variant.runtimeConfiguration
        val appIdProvider = variant.applicationId
        val appVersionNameValue = android.defaultConfig.versionName ?: ""
        val appVersionCodeValue = android.defaultConfig.versionCode ?: 0
        val appNdkVersionValue = android.ndkVersion
        val appCompileSdkValue = android.compileSdk ?: 0
        val appMinSdkValue = android.defaultConfig.minSdk ?: 0
        val appTargetSdkValue = android.defaultConfig.targetSdk ?: 0
        val outputFile = layout.buildDirectory.file("reports/release/runtime-dependencies.json")

        tasks.register("generateReleaseDependencyInventory") {
            group = "verification"
            description = "Exports the resolved release runtime dependency inventory for SBOM generation."
            inputs.files(runtimeConfig)
            outputs.file(outputFile)
            doLast {
                val digest = MessageDigest.getInstance("SHA-256")
                val artifacts = runtimeConfig.resolvedConfiguration.resolvedArtifacts.sortedBy {
                    "${it.moduleVersion.id.group}:${it.moduleVersion.id.name}:${it.moduleVersion.id.version}:${it.classifier ?: ""}:${it.extension}"
                }
                val seen = linkedMapOf<String, Map<String, String>>()
                for (artifact in artifacts) {
                    val id = artifact.moduleVersion.id
                    val key = "${id.group}:${id.name}:${id.version}:${artifact.classifier ?: ""}:${artifact.extension}"
                    digest.reset()
                    val sha256 = if (artifact.file.isFile) {
                        artifact.file.inputStream().use { input ->
                            val buf = ByteArray(8192)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                digest.update(buf, 0, n)
                            }
                        }
                        digest.digest().joinToString("") { "%02x".format(it) }
                    } else {
                        ""
                    }
                    val purl = buildString {
                        append("pkg:maven/${id.group}/${id.name}@${id.version}")
                        val qualifiers = mutableListOf<String>()
                        if (!artifact.classifier.isNullOrEmpty()) qualifiers += "classifier=${artifact.classifier}"
                        if (!artifact.extension.isNullOrEmpty() && artifact.extension != "jar") {
                            qualifiers += "type=${artifact.extension}"
                        }
                        if (qualifiers.isNotEmpty()) {
                            append("?").append(qualifiers.joinToString("&"))
                        }
                    }
                    seen[key] = linkedMapOf(
                        "group" to id.group,
                        "name" to id.name,
                        "version" to id.version,
                        "classifier" to (artifact.classifier ?: ""),
                        "extension" to artifact.extension.orEmpty(),
                        "file" to artifact.file.name,
                        "sha256" to sha256,
                        "purl" to purl,
                    )
                }
                val report = mapOf(
                    "applicationId" to appIdProvider.get(),
                    "versionName" to appVersionNameValue,
                    "versionCode" to appVersionCodeValue,
                    "ndkVersion" to appNdkVersionValue,
                    "compileSdk" to appCompileSdkValue,
                    "minSdk" to appMinSdkValue,
                    "targetSdk" to appTargetSdkValue,
                    "dependencies" to seen.values.toList(),
                )
                val out = outputFile.get().asFile
                out.parentFile.mkdirs()
                out.writeText(groovy.json.JsonOutput.toJson(report))
            }
        }
    }
}

val checkLauncherArtwork = tasks.register("checkLauncherArtwork") {
    val square = layout.projectDirectory.file("src/main/res/drawable-nodpi/launcher.png").asFile
    val wide = layout.projectDirectory.file("src/main/res/drawable-nodpi/launcher_banner.png").asFile
    inputs.files(square, wide)
    doLast {
        fun pixel(image: BufferedImage, x: Int, y: Int) = Color(image.getRGB(x, y), true)

        fun checkArtwork(file: File, w: Int, h: Int): BufferedImage {
            val image = ImageIO.read(file)
            val width = image.width
            val height = image.height
            check(width * h == height * w) { "Unexpected aspect ratio for $file" }

            for (y in 0 until height) {
                for (x in listOf(0, width - 1)) {
                    val c = pixel(image, x, y)
                    check(c.alpha == 255 &&
                        c.green > c.red + 10 && c.blue > c.red + 10 && c.blue < 160) { "Missing teal gradient at ($x,$y) in $file" }
                }
            }
            return image
        }

        val squareImage = checkArtwork(square, 1, 1)
        // The leaf and the silver foot must both reach the outermost 3% of the tile.
        for (edge in listOf(0, squareImage.height - 1)) {
            check((0 until squareImage.height * 3 / 100).any { dy ->
                val y = if (edge == 0) dy else edge - dy
                (squareImage.width / 4 until squareImage.width * 3 / 4).count { x ->
                    val c = pixel(squareImage, x, y)
                    c.alpha == 255 && (c.red > 100 || c.green > 150)
                } > squareImage.width / 50
            }) { "Missing artwork near y=$edge in $square" }
        }

        val wideImage = checkArtwork(wide, 16, 9)
        val width = wideImage.width
        val height = wideImage.height
        check(!wideImage.colorModel.hasAlpha()) { "Use an opaque RGB banner" }
        check(width == 1280 && height == 720) { "Unexpected dimensions ${width}x${height} for $wide" }

        // Sundae artwork centered around x=25% on the left side of the banner.
        val sundaePixels = (height / 6 until height * 5 / 6).sumOf { y ->
            (width * 15 / 100 until width * 35 / 100).count { x ->
                val c = pixel(wideImage, x, y)
                c.alpha == 255 && (c.red > 100 || c.green > 150)
            }
        }
        check(sundaePixels > width * height / 100) { "Missing left sundae artwork in $wide" }

        // Cream "iScreen" lettering on the right side (x45-93%, y37-57%).
        val letteringPixels = (height * 37 / 100 until height * 57 / 100).sumOf { y ->
            (width * 45 / 100 until width * 93 / 100).count { x ->
                val c = pixel(wideImage, x, y)
                c.alpha == 255 && c.red > 180 && c.green > 180 && c.blue > 140
            }
        }
        check(letteringPixels > width * height / 500) { "Missing right light lettering in $wide" }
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
    androidTestCompileOnly(fileTree("${android.sdkDirectory}/platforms/android-${android.compileSdk}/optional") {
        include("android.test.*.jar")
    })
}
