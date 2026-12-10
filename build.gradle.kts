plugins {
    // Apply the java-library plugin for API and implementation separation.
    `java-library`
    `maven-publish`
    application
    id("io.freefair.lombok") version "9.2.0"
}

group = "com.github.Skubiak0903"
version = "0.4.0"

dependencies {
    implementation("net.minestom:minestom:2026.10.07-26.2")
    
    implementation("org.slf4j:slf4j-api:2.0.17") // logger
    implementation("org.joml:joml:1.10.8") // quaternion math
    
    
    // Testing
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.slf4j:slf4j-simple:2.0.17")
}

val dev by sourceSets.creating

configurations[dev.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[dev.runtimeOnlyConfigurationName].extendsFrom(configurations.runtimeOnly.get())

dependencies {
    add(dev.implementationConfigurationName, sourceSets.main.get().output)
    add(dev.runtimeOnlyConfigurationName, "org.slf4j:slf4j-simple:2.0.17")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:deprecation")
}

application {
    mainClass = "io.github.skubiak0903.bdengine.BDProjectConverter"
}

tasks.jar {
    // Keep the published library artifact thin; application distributions include runtime dependencies.
}

tasks.register<JavaExec>("runTestServer") {
    group = "application"
    description = "Runs the local Minestom test server with scene.json."
    dependsOn(dev.classesTaskName)
    classpath = dev.runtimeClasspath
    mainClass = "io.github.skubiak0903.bdengine.dev.TestServer"
}


tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
    
    reports {
        junitXml.required = true
        html.required = true
    }
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
        }
    }
}