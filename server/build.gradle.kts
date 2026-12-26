plugins {
    alias(libs.plugins.spring.boot)
}

dependencies {
    implementation(project(":domain"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.flywaydb:flyway-core")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-opentelemetry")
    implementation(libs.springdoc)
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    constraints {
        runtimeOnly("at.yawk.lz4:lz4-java:1.11.4") {
            because("the version that the Kafka client asks for has known vulnerabilities")
        }
        runtimeOnly("org.xerial.snappy:snappy-java:1.1.10.9") {
            because("the version that the Kafka client asks for has known vulnerabilities")
        }
    }

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-kafka")
    testImplementation("org.awaitility:awaitility")
    testImplementation(libs.archunit)
    testImplementation(libs.jqwik)
}

springBoot {
    buildInfo()
}

tasks.named<Jar>("jar") {
    enabled = false
}

tasks.named<Test>("test") {
    // Each fork has its own database, so test classes cannot disturb each other.
    // The crash tests run the packaged service as a process of its own.
    dependsOn("bootJar")
    systemProperty("counterpost.jar", tasks.named<Jar>("bootJar").get().archiveFile.get().asFile.path)
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 3)
}
