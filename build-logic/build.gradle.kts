plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.plugin.errorprone)
    implementation(libs.plugin.nullaway)
    implementation(libs.plugin.spotless)
}
