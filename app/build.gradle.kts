import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("omalauncher.shared-app")
}

val sessionTests = providers.gradleProperty("sessionTests")

android {
    lint {
        disable += "MissingTranslation"
    }

    defaultConfig {
        applicationId = "dev.omalauncher"
        versionCode = 61
        versionName = "2.2.0"
        providers.gradleProperty("appIdSuffix").orNull?.let { applicationIdSuffix = it }
        providers.gradleProperty("versionNameSuffix").orNull?.let { versionNameSuffix = it }
        providers.gradleProperty("versionCode").orNull?.let { versionCode = it.toInt() }
        manifestPlaceholders["appLabel"] = providers.gradleProperty("appLabel").getOrElse("@string/app_name")
        buildConfigField("String", "UPDATES_REPO", "\"${providers.gradleProperty("updatesRepo").getOrElse("SimonSchubert/omalauncher")}\"")
    }

    sourceSets.getByName("main") { res.directories.add("${rootProject.file("core/src/main/res")}") }

    // Play's in-app updates library is closed source; F-Droid builds the foss flavor, without it.
    flavorDimensions += "store"
    productFlavors {
        create("foss") {
            dimension = "store"
            isDefault = true
        }
        create("play") { dimension = "store" }
    }
    sourceSets.getByName("foss") { res.directories.add("${rootProject.file("core/src/screen/res")}") }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    if (sessionTests.isPresent) {
        sourceSets.getByName("test").kotlin.directories.add("src/sessionTest/kotlin")
        testOptions.unitTests.isIncludeAndroidResources = true
        testOptions.unitTests.all { test ->
            sessionTests.get().ifEmpty { null }?.let { jars ->
                test.systemProperty("robolectric.offline", "true")
                test.systemProperty("robolectric.dependency.dir", jars)
            }
        }
    }

    buildTypes {
        // en-XA and ar-XB: text that stays plain English or left-to-right there isn't in res/ yet.
        debug { isPseudoLocalesEnabled = true }
    }
}

tasks.withType<Test>().configureEach {
    inputs.dir("src/main/assets/widgets")
    inputs.dir("src/main/cpp")
    inputs.dir(rootProject.file("core/src"))
    inputs.dir("src/main/assets")
    inputs.dir(rootProject.file("owl/src"))
    inputs.dir(rootProject.file("scripts"))
    inputs.dir(rootProject.file("patches"))
    inputs.files(rootProject.file("build.gradle.kts"), rootProject.file("settings.gradle.kts"), rootProject.file("owl/build.gradle.kts"))
    inputs.dir(rootProject.file("build-logic/src"))
    inputs.files(rootProject.fileTree("store") { include("**/*.py") })
}

abstract class CheckPlayPermissions : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowed: RegularFileProperty

    @get:OutputFile
    abstract val checked: RegularFileProperty

    @TaskAction
    fun check() {
        val declared =
            Regex("""<uses-permission(?:-sdk-23)?\s[^>]*?android:name="([^"]+)"""")
                .findAll(manifest.get().asFile.readText()).map { it.groupValues[1] }.toSortedSet()
        val listed = allowed.get().asFile.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSortedSet()
        val added = declared - listed
        val gone = listed - declared
        check(added.isEmpty()) {
            "The play build asks for ${added.joinToString()}, which app/play-permissions.txt doesn't list. A permission Play " +
                "restricts goes in app/src/foss/AndroidManifest.xml, and the code checks context.declares(...) before using it. " +
                "Add it to play-permissions.txt only when Play allows it for this app."
        }
        check(gone.isEmpty()) { "The play build no longer asks for ${gone.joinToString()}: remove it from app/play-permissions.txt" }
        checked.get().asFile.writeText(declared.joinToString("\n", postfix = "\n"))
    }
}

androidComponents {
    onVariants(selector().withFlavor("store" to "play")) { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val checkPermissions =
            tasks.register<CheckPlayPermissions>("check${name}Permissions") {
                manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                allowed.set(layout.projectDirectory.file("play-permissions.txt"))
                checked.set(layout.buildDirectory.file("intermediates/play-permissions/${variant.name}.txt"))
            }
        tasks.matching { it.name in setOf("assemble$name", "bundle$name", "lint$name") }.configureEach { dependsOn(checkPermissions) }
    }
}

dependencies {
    implementation(libs.zxing.core)
    "playImplementation"(libs.play.app.update)
    // Play's library brings fragment 1.0.0, too old for registerForActivityResult.
    "playImplementation"(libs.androidx.fragment)
    if (sessionTests.isPresent) testImplementation("org.robolectric:robolectric:4.18.1")
}
