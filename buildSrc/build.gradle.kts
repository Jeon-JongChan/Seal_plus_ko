plugins { `kotlin-dsl` }

repositories {
    mavenCentral()
    google()
}

dependencies {
    implementation(gradleApi())
    implementation(localGroovy())
}

kotlin { jvmToolchain(21) }

// buildSrc 컴파일 출력도 프로젝트 공통 .tools/build 아래로 모읍니다.
layout.buildDirectory.set(layout.projectDirectory.dir("../.tools/build/buildSrc"))
