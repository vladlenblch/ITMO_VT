package ru.itmo.kursach

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.repository.scalar
import ru.itmo.kursach.service.ClusterService
import ru.itmo.kursach.service.RentalService
import ru.itmo.kursach.service.WithdrawalService
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ConcurrencyIntegrationTest {
    @Test
    fun `booking and withdrawal confirmation cannot both win for one period`() = withDatabase { jdbc ->
        seed(jdbc)
        val rentalService = getBean(RentalService::class.java)
        val withdrawalService = getBean(WithdrawalService::class.java)
        val start = future(10)
        val end = start.plusHours(1)
        val request = withdrawalService.submit(1, WithdrawalRequest(1, "maintenance", start, end, future(2)))

        val outcomes = raceAgainstLock(jdbc, "SELECT id FROM equipment WHERE id=? FOR UPDATE", 1,
            { rentalService.book(2, 1, start, end) },
            { withdrawalService.confirm(1, request) },
        )

        assertEquals(1, outcomes.count { it.isSuccess })
        val rentalCount = jdbc.queryForObject(
            "SELECT count(*) FROM rental_resource rr JOIN rental r ON r.id=rr.rental_id WHERE rr.equipment_id=1 AND r.starts_at=?",
            Int::class.java, start,
        )!!
        val requestStatus = jdbc.queryForObject(
            "SELECT status FROM withdrawal_request WHERE id=?", String::class.java, request,
        )
        assertEquals(1, rentalCount + if (requestStatus == "confirmed") 1 else 0)
        assertTrue(requestStatus == "submitted" || requestStatus == "confirmed")
    }

    @Test
    fun `parallel final settlement consent applies the change once`() = withDatabase { jdbc ->
        seed(jdbc)
        val rentals = getBean(RentalService::class.java)
        val withdrawals = getBean(WithdrawalService::class.java)
        val start = future(10)
        val end = start.plusHours(1)
        val rental = rentals.book(2, 1, start, end)
        val request = withdrawals.submit(1, WithdrawalRequest(1, "maintenance", start, end, future(2)))
        val settlement = jdbc.queryForObject(
            "SELECT id FROM rental_settlement WHERE withdrawal_id=?", Long::class.java, request,
        )!!
        withdrawals.proposeSettlement(1, settlement,
            SettlementChange("shift_date", start.plusDays(2), end.plusDays(2)))
        assertEquals(false, withdrawals.consentSettlement(1, settlement))
        fun operationCount() = jdbc.scalar<Int>("SELECT count(*) FROM financial_operation WHERE rental_id=?", rental.id)
        val operationsBefore = operationCount()

        val outcomes = raceAgainstLock(jdbc, "SELECT id FROM withdrawal_request WHERE id=? FOR UPDATE", request,
            { withdrawals.consentSettlement(2, settlement) },
            { withdrawals.consentSettlement(2, settlement) },
        )

        assertTrue(outcomes.all { it.isSuccess && it.getOrThrow() })
        assertEquals(start.plusDays(2).toInstant(), jdbc.queryForObject(
            "SELECT starts_at FROM rental WHERE id=?", { rs, _ -> rs.getObject(1, OffsetDateTime::class.java) }, rental.id,
        )!!.toInstant())
        assertEquals(operationsBefore, operationCount())
        assertTrue(jdbc.queryForObject(
            "SELECT settlement_details::jsonb->>'applied'='true' FROM rental_settlement WHERE id=?",
            Boolean::class.java, settlement,
        ) == true)
    }

    @Test
    fun `parallel final cluster consent applies shares once and stale proposal preserves newer terms`() = withDatabase { jdbc ->
        seed(jdbc)
        val clusters = getBean(ClusterService::class.java)
        val start = future(30)
        val end = start.plusDays(2)
        val terms = ClusterTerms("original responsibility", "original distribution")
        val cluster = clusters.propose(1, terms, listOf(
            ClusterNode(2, start, end, BigDecimal("60.00")),
            ClusterNode(3, start, end, BigDecimal("40.00")),
        ))
        clusters.consentCreation(1, cluster)
        clusters.consentCreation(2, cluster)
        clusters.activate(1, cluster)
        val joining = clusters.proposeJoin(3, cluster, JoinRequest(ClusterNode(4, start, end, BigDecimal("20.00")),
            mapOf(1L to BigDecimal("45.00"), 2L to BigDecimal("35.00")),
            ClusterTerms("joined responsibility", "joined distribution")))
        assertEquals(false, clusters.consentJoin(1, joining))
        assertEquals(false, clusters.consentJoin(2, joining))

        val outcomes = raceAgainstLock(jdbc, "SELECT id FROM cluster WHERE id=? FOR NO KEY UPDATE", cluster,
            { clusters.consentJoin(3, joining) },
            { clusters.consentJoin(3, joining) },
        )

        assertTrue(outcomes.all { it.isSuccess && it.getOrThrow() })
        assertEquals(3, jdbc.scalar<Int>(
            "SELECT count(*) FROM cluster_inclusion WHERE cluster_id=? AND status='active'", cluster,
        ))
        assertEquals(listOf("45.00", "35.00", "20.00"), jdbc.queryForList(
            "SELECT income_share FROM cluster_inclusion WHERE cluster_id=? ORDER BY id",
            BigDecimal::class.java, cluster,
        ).map { it.toPlainString() })
        assertEquals("joined responsibility", jdbc.queryForObject(
            "SELECT responsibility_terms FROM cluster WHERE id=?", String::class.java, cluster,
        ))

        val stale = clusters.proposeJoin(4, cluster, JoinRequest(ClusterNode(5, start, end, BigDecimal("10.00")),
            mapOf(1L to BigDecimal("40.00"), 2L to BigDecimal("30.00"), joining to BigDecimal("20.00")),
            ClusterTerms("stale responsibility", "stale distribution")))
        assertEquals(false, clusters.consentJoin(1, stale))
        jdbc.update("UPDATE cluster SET responsibility_terms='concurrent external edit' WHERE id=?", cluster)

        val failure = assertThrows(IllegalStateException::class.java) { clusters.consentJoin(2, stale) }
        assertEquals("Proposal is stale", failure.message)
        assertEquals("concurrent external edit", jdbc.queryForObject(
            "SELECT responsibility_terms FROM cluster WHERE id=?", String::class.java, cluster,
        ))
        assertEquals("proposed", jdbc.queryForObject(
            "SELECT status FROM cluster_inclusion WHERE id=?", String::class.java, stale,
        ))
        assertEquals(1, jdbc.scalar<Int>("SELECT count(*) FROM inclusion_consent WHERE inclusion_id=?", stale))
    }

    private fun seed(jdbc: JdbcTemplate) {
        jdbc.update("""INSERT INTO account(login,password_hash) VALUES
            ('owner','test'),('tenant','test'),('second-owner','test'),('joining-owner','test'),('another-owner','test')""")
        jdbc.addEquipment(1, 1, 2, 3, 4)
        jdbc.addOffer(1, days = 90)
    }

    private fun future(days: Long): OffsetDateTime = OffsetDateTime.now()
        .plusDays(days).withMinute(0).withSecond(0).withNano(0)

    private fun <T> ConfigurableApplicationContext.raceAgainstLock(
        jdbc: JdbcTemplate,
        lockSql: String,
        lockId: Long,
        first: () -> T,
        second: () -> T,
    ): List<Result<T>> {
        checkNotNull(jdbc.dataSource).connection.use { blocker ->
            blocker.autoCommit = false
            blocker.prepareStatement(lockSql).use { statement ->
                statement.setLong(1, lockId)
                statement.executeQuery().use { result -> check(result.next()) { "Lock target was not found" } }
            }

            val ready = CountDownLatch(2)
            val release = CountDownLatch(1)
            val pool = Executors.newFixedThreadPool(2)
            val transactions = TransactionTemplate(getBean(PlatformTransactionManager::class.java))
            val pids = listOf(AtomicInteger(), AtomicInteger())
            try {
                val attempts = listOf(first, second).mapIndexed { index, action ->
                    pool.submit<Result<T>> {
                        runCatching {
                            checkNotNull(transactions.execute {
                                pids[index].set(jdbc.queryForObject("SELECT pg_backend_pid()", Int::class.java)!!)
                                ready.countDown()
                                check(release.await(10, TimeUnit.SECONDS)) { "Race start timed out" }
                                action()
                            })
                        }
                    }
                }
                check(ready.await(10, TimeUnit.SECONDS)) { "Race participants did not become ready" }
                release.countDown()
                awaitBothWaiting(jdbc, pids.map { it.get() })
                blocker.commit()
                return attempts.map { it.get(30, TimeUnit.SECONDS) }
            } finally {
                release.countDown()
                pool.shutdownNow()
            }
        }
    }

    private fun awaitBothWaiting(jdbc: JdbcTemplate, pids: List<Int>) {
        check(pids.all { it > 0 }) { "Race participants did not publish their PostgreSQL backend PIDs" }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < deadline) {
            val waiting = jdbc.queryForObject(
                "SELECT count(*) FROM pg_stat_activity WHERE pid IN (?,?) AND wait_event_type='Lock'",
                Int::class.java, pids[0], pids[1],
            )!!
            if (waiting == 2) return
            Thread.sleep(10)
        }
        throw AssertionError("Both calls did not reach the contested row lock")
    }
}
