import javax.inject.Inject

plugins {
    id("com.android.application")
}

val versionCodeProp = providers.gradleProperty("appVersionCode").get().toInt()
val versionNameProp = providers.gradleProperty("appVersionName").get()

abstract class SyncWeb @Inject constructor(private val fs: FileSystemOperations) : DefaultTask() {
    @get:InputDirectory
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        fs.sync {
            from(source) {
                exclude("test/**", "package.json", "node_modules/**")
            }
            into(output.dir("web"))
        }
    }
}

val syncWeb = tasks.register<SyncWeb>("syncWeb") {
    source.set(rootProject.layout.projectDirectory.dir("web"))
}

android {
    namespace = "com.xaika.freebie"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xaika.freebie"
        minSdk = 30
        targetSdk = 35
        versionCode = versionCodeProp
        versionName = versionNameProp
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("dev-debug.p12")
            storePassword = "android"
            keyAlias = "dev"
            keyPassword = "android"
        }
        create("release") {
            val store = System.getenv("SIGNING_STORE_FILE")
            if (store != null) {
                storeFile = file(store)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            manifestPlaceholders["appLabel"] = "Obelisk dev"
        }
        release {
            manifestPlaceholders["appLabel"] = "@string/app_name"
            isMinifyEnabled = false
            if (System.getenv("SIGNING_STORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        aidl = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":core"))
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(syncWeb, SyncWeb::output)
    }
}
