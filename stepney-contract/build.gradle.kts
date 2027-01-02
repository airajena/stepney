// What the services say to each other: the .proto files, the Java classes made from them, and how calls are made.

import net.ltgt.gradle.errorprone.errorprone

plugins {
    id("stepney.java-conventions")
    `java-library`
    alias(libs.plugins.protobuf)
}

dependencies {
    api(platform(libs.grpc.bom))
    api(libs.grpc.protobuf)
    api(libs.grpc.stub)
    api(libs.protobuf.java)
    implementation(libs.grpc.netty)
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${libs.versions.protobuf.get()}"
    }
    plugins {
        create("grpc") {
            artifact = "io.grpc:protoc-gen-grpc-java:${libs.versions.grpc.get()}"
        }
    }
    generateProtoTasks {
        all().configureEach {
            plugins {
                create("grpc") {
                    // Otherwise the classes ask for an annotation that no library here brings.
                    option("@generated=omit")
                }
            }
        }
    }
}

tasks.compileJava {
    // The generated classes have these two, and we cannot change them. All other warnings still fail the build.
    options.compilerArgs.replaceAll { if (it == "-Xlint:all") "-Xlint:all,-serial,-fallthrough" else it }
    options.errorprone.excludedPaths = ".*/build/generated/.*"
}
