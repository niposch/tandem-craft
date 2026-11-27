plugins {
    id("dev.kikugie.stonecutter")
    id("dev.isxander.modstitch.base") version "0.8.4" apply false
}

stonecutter active file("versions/current")

repositories {
    mavenCentral()
}

tasks.register("clean") {
    group = "build"
    delete(layout.buildDirectory)
}
