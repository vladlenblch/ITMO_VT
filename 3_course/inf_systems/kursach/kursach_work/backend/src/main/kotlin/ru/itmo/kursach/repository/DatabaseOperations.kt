package ru.itmo.kursach.repository

import jakarta.persistence.EntityManager
import java.time.OffsetDateTime
import org.springframework.jdbc.UncategorizedSQLException
import org.springframework.jdbc.core.*
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.*
import ru.itmo.kursach.exception.ProcedureConflict

internal inline fun <reified T : Any> JdbcTemplate.rows(sql: String, vararg args: Any?) =
    query(sql, DataClassRowMapper(T::class.java), *args)
internal inline fun <reified T : Any> JdbcTemplate.row(sql: String, vararg args: Any?) =
    checkNotNull(queryForObject(sql, DataClassRowMapper(T::class.java), *args))
internal inline fun <reified T : Any> JdbcTemplate.scalar(sql: String, vararg args: Any?): T =
    checkNotNull(queryForObject(sql, T::class.java, *args))
internal fun JdbcTemplate.longs(sql: String, vararg args: Any?) = queryForList(sql, Long::class.java, *args)

@Repository @Transactional(propagation = Propagation.MANDATORY)
class DatabaseOperations(private val jdbc: JdbcTemplate, private val entities: EntityManager) {
    fun deposit(account: Long, party: String, cost: java.math.BigDecimal) =
        jdbc.scalar<java.math.BigDecimal>("SELECT amount FROM deposit_quote(?,?,?)", account, party, cost)
    fun isFree(equipment: Long, start: OffsetDateTime, end: OffsetDateTime) =
        jdbc.scalar<Boolean>("SELECT is_equipment_free(?, ?, ?)", equipment, start, end)
    fun isAvailable(equipment: Long, start: OffsetDateTime, end: OffsetDateTime, offer: Long) =
        jdbc.scalar<Boolean>("SELECT is_equipment_available(?, ?, ?, NULL, ?)", equipment, start, end, offer)

    fun rent(offer: Long, actor: Long, start: OffsetDateTime, end: OffsetDateTime, rental: Long? = null) =
        call { jdbc.scalar<Long>("CALL uc_rent_compute(?, ?, ?, ?, ?::bigint)", offer, actor, start, end, rental) }
    fun withdraw(equipment: Long, provider: Long, reason: String, from: OffsetDateTime,
                 to: OffsetDateTime?, deadline: OffsetDateTime?, request: Long? = null) = call {
        jdbc.scalar<Long>("CALL uc_withdraw_equipment(?, ?, ?, ?, ?::timestamptz, ?::timestamptz, ?::bigint)",
            equipment, provider, reason, from, to, deadline, request)
    }
    fun activateCluster(cluster: Long) = call { jdbc.update("CALL uc_create_cluster(?)", cluster) }
    fun joinCluster(inclusion: Long, provider: Long) = call { jdbc.update("CALL uc_join_cluster(?, ?)", inclusion, provider) }

    private fun <T> call(procedure: () -> T): T {
        entities.flush()
        return try {
            procedure().also { entities.clear() }
        } catch (e: UncategorizedSQLException) {
            if (e.sqlException?.sqlState == "P0001") throw ProcedureConflict(e)
            throw e
        }
    }
}
