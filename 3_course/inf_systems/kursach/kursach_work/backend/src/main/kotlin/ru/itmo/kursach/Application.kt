package ru.itmo.kursach

import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.info.Info
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

@OpenAPIDefinition(info = Info(title = "Аренда вычислительных мощностей", version = "3.0"))
@EnableScheduling
@SpringBootApplication class Application

fun main(args: Array<String>) { runApplication<Application>(*args) }
