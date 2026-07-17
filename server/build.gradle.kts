plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ktor)
}

group = "com.tiooooo.bincang"
version = "1.0.0"
application {
    mainClass = "com.tiooooo.bincang.ApplicationKt"
}

dependencies {
    api(projects.core)
    implementation(libs.logback)
    implementation(libs.hikari)
    implementation(libs.postgresql)
    implementation(libs.bcrypt)
    implementation(libs.lettuce)
    implementation(libs.ktor.serverAuth)
    implementation(libs.ktor.serverAuthJwt)
    implementation(libs.ktor.serverCallLogging)
    implementation(libs.ktor.serverContentNegotiation)
    implementation(libs.ktor.serverCors)
    implementation(libs.ktor.serverCore)
    implementation(libs.ktor.serverNetty)
    implementation(libs.ktor.serverStatusPages)
    implementation(libs.ktor.serverWebSockets)
    implementation(libs.ktor.serializationKotlinxJsonJvm)
    testImplementation(libs.h2)
    testImplementation(libs.ktor.clientWebSockets)
    testImplementation(libs.ktor.serverTestHost)
    testImplementation(libs.kotlin.testJunit)
}
