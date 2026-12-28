plugins {
    kotlin("jvm")
    application
}

dependencies {
    implementation(project(":verification"))
}

kotlin {
    compilerOptions { allWarningsAsErrors = true }
}

application {
    mainClass = "depano.essai.EssaiKt"
}
