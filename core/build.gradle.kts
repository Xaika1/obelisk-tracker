plugins {
    `java-library`
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("assets", rootProject.file("app/src/main/assets").absolutePath)
    systemProperty("screens", rootProject.file("../screens/export").absolutePath)
    systemProperty("cards", rootProject.file("../notes/screens/cards").absolutePath)
    systemProperty("exports", rootProject.file("../exports").absolutePath)
    systemProperty("java.awt.headless", "true")
    testLogging {
        events("failed", "standard_out")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
