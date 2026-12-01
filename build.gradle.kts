plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.room) apply false
}

buildscript {
    repositories {
        mavenCentral()
        google()
    }
}

// 루트·하위 모듈의 모든 빌드 생성물을 .tools/build 아래에 모으고 clean은 해당 폴더만 정리합니다.
val sharedBuildRoot = layout.projectDirectory.dir(".tools/build")
layout.buildDirectory.set(sharedBuildRoot.dir("root"))
subprojects {
    layout.buildDirectory.set(sharedBuildRoot.dir(name))
}

tasks.register("clean", Delete::class) {
    delete(sharedBuildRoot)
}

