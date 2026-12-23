package ru.itmo.kursach.exception

import java.sql.SQLException
import java.time.DateTimeException
import org.springframework.dao.*
import org.springframework.jdbc.UncategorizedSQLException
import org.springframework.http.ProblemDetail
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.http.HttpStatus.*
import org.springframework.web.bind.annotation.ResponseStatus

@ResponseStatus(BAD_REQUEST) class InvalidBooking(message: String) : IllegalArgumentException(message)
@ResponseStatus(FORBIDDEN) class ForbiddenOperation(message: String) : IllegalArgumentException(message)
@ResponseStatus(NOT_FOUND) class MissingObject(message: String) : NoSuchElementException(message)
@ResponseStatus(CONFLICT) class BusinessConflict(message: String) : IllegalStateException(message)
@ResponseStatus(CONFLICT) class ProcedureConflict(cause: DataAccessException) : DataAccessException("Procedure rejected the operation", cause)
class InvalidStoredRental(id: Long) : IllegalStateException("Invalid stored rental: $id")

fun requireParticipant(condition: Boolean, message: String = "Only a participant can perform this operation") {
    if (!condition) throw ForbiddenOperation(message)
}
inline fun ensure(condition: Boolean, lazyMessage: () -> String = { "Operation conflicts with current state" }) {
    if (!condition) throw BusinessConflict(lazyMessage())
}

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(IllegalArgumentException::class, BusinessConflict::class, NoSuchElementException::class,
        EmptyResultDataAccessException::class, DateTimeException::class, DataIntegrityViolationException::class,
        ProcedureConflict::class, UncategorizedSQLException::class)
    fun explain(e: Exception): ProblemDetail {
        val sql = (e as? DataAccessException)?.mostSpecificCause as? SQLException
        val status = when {
            e is ForbiddenOperation -> FORBIDDEN
            e is NoSuchElementException || e is EmptyResultDataAccessException || sql?.sqlState == "23503" -> NOT_FOUND
            e is BusinessConflict || sql?.sqlState == "P0001" || sql?.sqlState == "23505" -> CONFLICT
            e is UncategorizedSQLException -> throw e
            else -> BAD_REQUEST
        }
        val reason = when {
            sql?.sqlState == "P0001" -> sql.message?.substringBefore('\n')?.substringAfter(": ")
            e is IllegalArgumentException || e is BusinessConflict || e is MissingObject -> e.message
            e is DateTimeException -> "Проверьте время и часовой пояс"
            else -> null
        }
        val fallback = when (status) {
            NOT_FOUND -> "Запись не найдена"
            FORBIDDEN -> "У участника нет прав на это действие"
            CONFLICT -> "Условия изменились. Обновите данные"
            else -> "Проверьте значения полей"
        }
        return ProblemDetail.forStatusAndDetail(status, reason?.takeIf { it.any { c -> c in 'А'..'я' } } ?: fallback)
    }
}
