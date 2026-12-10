plugins {
    application
}

dependencies {
    implementation(project(":common"))
}

application {
    mainClass.set("com.proyecto.simulator.MainKt")
}
