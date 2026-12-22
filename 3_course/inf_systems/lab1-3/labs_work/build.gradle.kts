plugins {
    java
    war
}

group = "ru.vladlenblch"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

dependencies {
    compileOnly("jakarta.platform:jakarta.jakartaee-web-api:10.0.0")
    compileOnly("org.eclipse.persistence:org.eclipse.persistence.jpa:4.0.1")
    compileOnly("org.infinispan:infinispan-component-annotations:16.3.2")

    implementation("org.primefaces:primefaces:14.0.0:jakarta")
    implementation("com.zaxxer:HikariCP:6.3.3")
    implementation("org.infinispan:infinispan-core:16.3.2")
    implementation(platform("software.amazon.awssdk:bom:2.59.8"))
    implementation("software.amazon.awssdk:s3") {
        exclude(group = "software.amazon.awssdk", module = "apache5-client")
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    implementation("software.amazon.awssdk:url-connection-client")

    implementation("org.postgresql:postgresql:42.7.7")
}

configurations.configureEach {
    exclude(group = "jakarta.persistence", module = "jakarta.persistence-api")
    exclude(group = "jakarta.transaction", module = "jakarta.transaction-api")
}
