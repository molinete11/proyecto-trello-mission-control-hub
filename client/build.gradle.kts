plugins {
    application
}

dependencies {
    implementation(project(":common"))
}

application {
    mainClass.set("com.proyecto.client.MainKt")
}

// Necesario para que Gradle reenvie la consola al proceso interactivo.
tasks.named<JavaExec>("run") {
    standardInput = System.`in`
}
