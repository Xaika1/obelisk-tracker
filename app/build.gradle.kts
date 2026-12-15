plugins {
    id("com.android.application")
}

val versionCodeProp = providers.gradleProperty("appVersionCode").get().toInt()
val versionNameProp = providers.gradleProperty("appVersionName").get()

val webAssets = layout.buildDirectory.dir("generated/webAssets")

val syncWeb by tasks.registering(Sync::class) {
    from(rootProject.file("web")) {
        exclude("test/**", "package.json", "node_modules/**")
    }
    into(webAssets.map { it.dir("web") })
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
        release {
            isMinifyEnabled = false
            if (System.getenv("SIGNING_STORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(webAssets)
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation(project(":core"))
}

tasks.named("preBuild") {
    dependsOn(syncWeb)
}
