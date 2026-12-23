package ru.itmo.kursach

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertNotNull
import org.springframework.boot.autoconfigure.SpringBootApplication

class StorageBootstrapTest {
    @Test
    fun `application has a Spring Boot entry point`() {
        val application = Class.forName("ru.itmo.kursach.Application")
        assertNotNull(application.getAnnotation(SpringBootApplication::class.java))
    }
}
