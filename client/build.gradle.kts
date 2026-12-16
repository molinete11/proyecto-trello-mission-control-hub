plugins {
    application
}

dependencies {
    implementation(project(":common"))
}

application {
    mainClass.set("com.proyecto.client.MainKt")
}

tasks.named<JavaExec>("run") {
    // El cliente es interactivo: reenvía la entrada estándar a la aplicación.
    standardInput = System.`in`
}
