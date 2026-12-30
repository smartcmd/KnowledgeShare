plugins {
    java
    id("org.springframework.boot") version "4.0.11"
}

group = "me.daoge"
version = "1.0.0"
java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }
repositories { mavenCentral() }

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.0.11"))
    implementation(platform("org.springframework.ai:spring-ai-bom:2.0.4"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.mybatis.spring.boot:mybatis-spring-boot-starter:4.0.1")
    implementation("org.springframework.ai:spring-ai-openai")
    implementation("org.springframework.security:spring-security-crypto")
    implementation("com.github.ben-manes.caffeine:caffeine")
    implementation("com.fasterxml.jackson.core:jackson-databind")
    runtimeOnly("com.mysql:mysql-connector-j")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
tasks.test { useJUnitPlatform() }
tasks.bootJar { archiveFileName = "hub.jar" }
tasks.register("resolveAll") { doLast { configurations.testRuntimeClasspath.get().resolve() } }
