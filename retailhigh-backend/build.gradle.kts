plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.retailhigh"
version = "0.1.0-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1")
    implementation("io.jsonwebtoken:jjwt-api:0.13.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:0.13.0")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-jdbc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
    testImplementation("org.postgresql:postgresql")
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
}

tasks.named<Test>("test") {
    systemProperty("spring.profiles.active", "test")
    useJUnitPlatform {
        excludeTags("benchmark")
    }
    doFirst {
        if (System.getenv("CI") != "true" && System.getenv("RETAILHIGH_TEST_DB_URL") == null) {
            val dbUser = System.getenv("RETAILHIGH_TEST_DB_USERNAME")
                ?: System.getenv("RETAILHIGH_DB_USERNAME")
                ?: System.getenv("USER")
                ?: "retailhigh"
            val check = ProcessBuilder(
                "bash", "-lc",
                "command -v psql >/dev/null 2>&1 || exit 0; " +
                    "psql -h 127.0.0.1 -p 5433 -U \"\$TEST_DB_USER\" -d postgres -tAc \"SELECT 1 FROM pg_database WHERE datname = 'retailhigh_test';\" 2>/dev/null | grep -q 1 " +
                    "|| psql -h 127.0.0.1 -p 5433 -U \"\$TEST_DB_USER\" -d postgres -c \"CREATE DATABASE retailhigh_test;\""
            ).apply {
                environment()["TEST_DB_USER"] = dbUser
                System.getenv("RETAILHIGH_TEST_DB_PASSWORD")?.let { environment()["PGPASSWORD"] = it }
                    ?: System.getenv("RETAILHIGH_DB_PASSWORD")?.let { environment()["PGPASSWORD"] = it }
                inheritIO()
            }.start()
            val exitCode = check.waitFor()
            if (exitCode != 0) {
                throw GradleException("Failed to verify or create isolated test database 'retailhigh_test' on 127.0.0.1:5433")
            }
        }
    }
}

tasks.register<Test>("benchmark") {
    description = "Runs scale performance benchmarks and EXPLAIN ANALYZE verification"
    group = "verification"
    systemProperty("spring.profiles.active", "test")
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("benchmark")
    }
    testLogging {
        showStandardStreams = true
    }
}
