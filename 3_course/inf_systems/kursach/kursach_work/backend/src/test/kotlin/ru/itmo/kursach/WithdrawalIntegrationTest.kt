package ru.itmo.kursach

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.exception.BusinessConflict
import ru.itmo.kursach.repository.scalar
import ru.itmo.kursach.service.RentalService
import ru.itmo.kursach.service.WithdrawalService
import java.time.OffsetDateTime

class WithdrawalIntegrationTest {
    @Test
    fun `permanent withdrawal retires the offer only when it starts`() = withDatabase { jdbc ->
        jdbc.prepareRentalOffer()
        val service = getBean(WithdrawalService::class.java)
        val start = OffsetDateTime.now().plusDays(2)
        val request = service.submit(1, WithdrawalRequest(1, "retire", start, null, start.minusDays(1)))
        service.confirm(1, request)
        jdbc.execute("SELECT refresh_rentals()")
        assertEquals("published", jdbc.scalar<String>("SELECT publication_status FROM offer"))
        jdbc.update("UPDATE withdrawal_request SET withdrawal_from=now() WHERE id=?", request)
        jdbc.execute("SELECT refresh_rentals()")
        assertEquals("withdrawn", jdbc.scalar<String>("SELECT publication_status FROM offer"))
        assertEquals("unavailable", jdbc.scalar<String>("SELECT status FROM equipment WHERE id=1"))
    }

    @Test
    fun `expired consent can be renewed and agreed terms still allow a move`() = withDatabase { jdbc ->
        val offer = jdbc.prepareRentalOffer()
        val service = getBean(WithdrawalService::class.java)
        val start = OffsetDateTime.now().plusDays(3).withNano(0)
        val request = WithdrawalRequest(1, "repair", start, start.plusHours(1), start.minusDays(2))
        assertThrows(IllegalArgumentException::class.java) {
            service.submit(1, request.copy(from = start.minusDays(5), to = start.minusDays(4)))
        }
        val rental = getBean(RentalService::class.java).book(2, offer, start, start.plusHours(1))
        val first = service.submit(1, request)
        val second = service.submit(1, request)
        val id = service.settlements(1, first).single().id
        val terms = SettlementChange("change_terms", terms = "revised")
        val old = service.proposeSettlement(1, id, terms)
        service.consentSettlement(1, id)
        jdbc.update("UPDATE rental_settlement SET response_deadline=now() WHERE id=?", id)
        assertThrows(BusinessConflict::class.java) { service.consentSettlement(2, id) }
        val renewed = service.refreshSettlements(1, first, start.minusDays(1)).single()
        assertFalse(renewed.providerConfirmed)
        assertNull(renewed.change)
        service.proposeSettlement(1, id, terms)
        assertThrows(BusinessConflict::class.java) { service.consentSettlement(2, id, old.revision) }
        service.consentSettlement(1, id)
        assertTrue(service.consentSettlement(2, id))
        assertTrue(service.settlement(1, id).conflicting)
        assertThrows(BusinessConflict::class.java) { service.confirm(1, first) }
        val move = SettlementChange("shift_date", start.plusDays(1), start.plusDays(1).plusHours(1))
        service.proposeSettlement(1, id, move)
        service.consentSettlement(2, id)
        assertTrue(service.consentSettlement(1, id))
        assertEquals("revised", jdbc.scalar<String>("SELECT accepted_terms FROM rental WHERE id=?", rental.id))
        val stale = service.refreshSettlements(1, second, start.minusDays(1)).single()
        assertFalse(stale.conflicting)
        assertThrows(BusinessConflict::class.java) { service.proposeSettlement(1, stale.id, terms) }
        assertEquals(first, service.confirm(1, first))
        assertEquals(1, jdbc.scalar<Int>("SELECT count(*) FROM notification WHERE object_type='withdrawal_request' AND object_id=?", first))
    }
}
