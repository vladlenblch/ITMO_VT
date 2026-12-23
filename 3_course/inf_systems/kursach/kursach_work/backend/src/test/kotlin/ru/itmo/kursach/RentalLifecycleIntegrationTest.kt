package ru.itmo.kursach

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import ru.itmo.kursach.dto.BookingRequest
import ru.itmo.kursach.exception.BusinessConflict
import ru.itmo.kursach.repository.scalar
import ru.itmo.kursach.service.CatalogService
import ru.itmo.kursach.service.RentalService
import java.math.BigDecimal
import java.time.OffsetDateTime

class RentalLifecycleIntegrationTest {
    @Test
    fun `quote matches charges and completion returns each deposit once`() = withDatabase { jdbc ->
        val offer = jdbc.prepareRentalOffer()
        val rentals = getBean(RentalService::class.java)
        val start = OffsetDateTime.now().plusDays(1).withNano(0)
        val end = start.plusMinutes(90)
        val preview = getBean(CatalogService::class.java).availability(offer, start, end, 2)
        assertEquals(BigDecimal("150.00"), preview.cost)
        assertEquals(BigDecimal("22.50"), preview.deposit)
        val quote = BookingRequest(2, offer, start, end, true, preview.cost, preview.deposit, preview.equipmentIds)
        assertThrows(BusinessConflict::class.java) {
            rentals.book(2, offer, start, end, quote = quote.copy(expectedDeposit = BigDecimal.ONE))
        }
        assertEquals(0, jdbc.scalar<Int>("SELECT count(*) FROM financial_operation"))
        val rental = rentals.book(2, offer, start, end, quote = quote)
        assertEquals(preview.cost, rental.cost)
        assertEquals(preview.deposit, rentals.details(2, rental.id).deposits.single().amount)
        assertEquals(2, jdbc.scalar<Int>("SELECT count(DISTINCT account_id) FROM notification WHERE kind='rental' AND object_id=?", rental.id))
        assertEquals(1, jdbc.scalar<Int>("SELECT count(*) FROM audit_log WHERE action_type='rental_confirm'"))

        // Сдвигаем время только в изолированной фикстуре, без ожидания по таймеру.
        jdbc.update("UPDATE availability_period SET starts_at=now()-interval '1 day'")
        jdbc.update("UPDATE rental SET starts_at=now()-interval '1 hour', ends_at=now()+interval '30 minutes'")
        jdbc.execute("SELECT refresh_rentals()")
        assertEquals("active", rentals.get(2, rental.id).status)
        jdbc.update("UPDATE rental SET ends_at=now()-interval '1 minute'")
        repeat(2) { jdbc.execute("SELECT refresh_rentals()") }
        assertEquals("completed", rentals.get(2, rental.id).status)
        assertEquals(2, jdbc.scalar<Int>("SELECT count(*) FROM deposit WHERE status='returned'"))
        assertEquals(2, jdbc.scalar<Int>("SELECT count(*) FROM financial_operation WHERE operation_type='deposit_return'"))
        assertEquals(2, jdbc.scalar<Int>("SELECT count(*) FROM notification WHERE kind='deposit'"))
    }
}
