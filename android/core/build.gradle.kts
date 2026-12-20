// The app without its screens: the add-on engine, the models, subtitles, the TV's messages and the backup format.
// Plain Kotlin (no Android), so it's tested on any JVM: ./gradlew :core:test
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api(libs.coroutines.core)
    api(libs.serialization.json)
    api(libs.okhttp)
    // Its query language (Groovy, jparsec) and the Caffeine cache aren't needed: the app reads calendars only.
    implementation(libs.ical4j) {
        exclude(group = "org.apache.groovy")
        exclude(group = "org.codehaus.groovy")
        exclude(group = "org.jparsec")
        exclude(group = "com.github.ben-manes.caffeine")
    }
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
