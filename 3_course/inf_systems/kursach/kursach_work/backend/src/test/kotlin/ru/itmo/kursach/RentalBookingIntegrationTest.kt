package ru.itmo.kursach

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.springframework.dao.DataAccessException
import ru.itmo.kursach.exception.ForbiddenOperation
import ru.itmo.kursach.repository.scalar
import ru.itmo.kursach.service.RentalService
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class RentalBookingIntegrationTest {
    @Test
    fun bookRental() = withBookingOffer { jdbc, offer, start ->
        val rentals = getBean(RentalService::class.java)

        val rental = rentals.book(actor = 2, offer = offer, start = start, end = start.plusHours(1), acceptedTerms = true)

        assertEquals("confirmed", rental.status)
        assertEquals(BigDecimal("100.00"), rental.cost)
        assertEquals(listOf(1L), rentals.details(2, rental.id).equipmentIds)
        assertEquals(2, jdbc.scalar<Int>("SELECT count(*) FROM deposit WHERE rental_id=? AND status='held'", rental.id))
        assertEquals(setOf("rental_payment", "deposit_hold"), rentals.financialOperations(2, rental.id).map { it.type }.toSet())
        assertEquals(listOf("deposit_hold"), rentals.financialOperations(1, rental.id).map { it.type })

        assertThrows(ForbiddenOperation::class.java) { rentals.get(999, rental.id) }
        assertThrows(ForbiddenOperation::class.java) { rentals.confirm(2, rental.id) }
        assertThrows(ForbiddenOperation::class.java) { rentals.financialOperations(999, rental.id) }
        rental.id
    }

    @Test
    fun `booking charges each tariff and rejects gaps even within the last hour`() = withDatabase { jdbc ->
        val offer = jdbc.prepareRentalOffer()
        val rentals = getBean(RentalService::class.java)
        val start = OffsetDateTime.now(ZoneOffset.UTC).plusDays(1).withHour(6).withMinute(30).withSecond(0).withNano(0)
        jdbc.update("UPDATE tariff SET time_to='07:00', price_per_hour=60")
        jdbc.update("""INSERT INTO tariff(offer_id,day_of_week,time_from,time_to,price_per_hour)
            SELECT ?,d,'07:00','24:00',120 FROM generate_series(1,7) d""", offer)
        assertEquals(BigDecimal("90.00"), rentals.book(2, offer, start, start.plusHours(1)).cost)
        val late = start.withHour(23)
        assertEquals(BigDecimal("90.00"), rentals.book(2, offer, late, late.plusHours(1)).cost)
        jdbc.update("UPDATE tariff SET time_from='07:15' WHERE time_from='07:00'")
        assertThrows(DataAccessException::class.java) {
            rentals.book(2, offer, start.plusDays(2), start.plusDays(2).plusHours(1))
        }
        assertEquals(2, jdbc.scalar<Int>("SELECT count(*) FROM rental"))

        val beforeJump = OffsetDateTime.parse("2030-10-05T15:15Z")
        val afterJump = beforeJump.plusHours(1)
        jdbc.update("UPDATE offer SET timezone='Australia/Lord_Howe'")
        jdbc.update("UPDATE availability_period SET starts_at=?,ends_at=?", beforeJump, afterJump)
        jdbc.update("UPDATE tariff SET time_to='02:15' WHERE price_per_hour=60")
        jdbc.update("UPDATE tariff SET time_from='02:15' WHERE price_per_hour=120")
        assertEquals(BigDecimal("105.00"), rentals.book(2, offer, beforeJump, afterJump).cost)
    }

    @Test
    fun `only one concurrent booking of the same equipment succeeds`() = withDatabase { jdbc ->
        val offer = jdbc.prepareRentalOffer()
        val rentals = getBean(RentalService::class.java)
        val start = OffsetDateTime.now().plusDays(1)
        val ready = CountDownLatch(2)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val attempts = (1..2).map {
                pool.submit<Boolean> {
                    ready.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    try {
                        rentals.book(2, offer, start, start.plusHours(1))
                        true
                    } catch (_: DataAccessException) {
                        false
                    }
                }
            }
            check(ready.await(10, TimeUnit.SECONDS))
            release.countDown()
            assertEquals(1, attempts.count { it.get(20, TimeUnit.SECONDS) })
        } finally {
            pool.shutdownNow()
        }
        assertEquals(1, jdbc.scalar<Int>("SELECT count(*) FROM rental WHERE status='confirmed'"))
    }
}
