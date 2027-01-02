plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.plugin.errorprone)
    implementation(libs.plugin.nullaway)
    implementation(libs.plugin.pitest)
    implementation(libs.plugin.spotless)
    implementation(libs.plugin.spring.boot)
}
