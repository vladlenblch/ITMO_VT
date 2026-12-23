package ru.itmo.kursach

import java.math.BigDecimal
import java.time.OffsetDateTime
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.exception.BusinessConflict
import ru.itmo.kursach.repository.scalar
import ru.itmo.kursach.service.*

class ClusterWindowIntegrationTest {
    @Test
    fun `a join preserves published periods and the resources of existing contracts`() = withDatabase { jdbc ->
        jdbc.update("INSERT INTO account(login,password_hash) VALUES ('a','t'),('b','t'),('c','t'),('tenant','t')")
        jdbc.addEquipment(1, 2, 3)
        val clusters = getBean(ClusterService::class.java)
        val rentals = getBean(RentalService::class.java)
        val withdrawals = getBean(WithdrawalService::class.java)
        val start = OffsetDateTime.now().plusDays(3).withNano(0)
        val end = start.plusHours(4)
        val a = ClusterNode(1, start, end, BigDecimal(50))
        val b = a.copy(equipment = 2)
        val terms = ClusterTerms("each", "by share")
        assertThrows(IllegalArgumentException::class.java) {
            clusters.propose(1, terms, listOf(a, b.copy(start = end, end = end.plusHours(1))))
        }
        val id = clusters.propose(1, terms, listOf(a, b))
        clusters.consentCreation(1, id)
        clusters.consentCreation(2, id)
        val active = clusters.activate(1, id)
        val offer = getBean(CatalogService::class.java).publishOffer(1, OfferRequest(clusterId = id,
            availability = listOf(AvailabilityPeriod(start, end)),
            tariffs = (1..7).map { TariffPeriod(it, "00:00", "24:00", BigDecimal(100)) })).offer.id
        val rental = rentals.book(4, offer, start, start.plusHours(1))
        val c = a.copy(equipment = 3, share = BigDecimal(20))
        val request = JoinRequest(c, active.members.associate { it.id to BigDecimal(40) }, terms)
        assertThrows(BusinessConflict::class.java) {
            clusters.proposeJoin(3, id, request.copy(node = c.copy(start = start.plusHours(1))))
        }
        val first = clusters.proposeJoin(3, id, request)
        val rejected = clusters.getJoinProposal(2, first)
        clusters.rejectJoin(2, first, rejected.revision)
        val join = clusters.proposeJoin(3, id, request)
        assertThrows(BusinessConflict::class.java) { clusters.rejectJoin(2, join, rejected.revision) }
        val guest = clusters.get(4, id)
        assertTrue(guest.joinPending)
        assertTrue(guest.joins.isEmpty())
        val old = clusters.getJoinProposal(2, join)
        clusters.reviseJoin(3, join, JoinRevision(start, end, c.share, request.shares, terms.copy(income = "new")))
        clusters.consentJoin(1, join)
        assertThrows(BusinessConflict::class.java) { clusters.rejectJoin(2, join, old.revision) }
        assertEquals(listOf(1L), clusters.getJoinProposal(2, join).consents)
        clusters.consentJoin(2, join)
        assertTrue(clusters.consentJoin(3, join))
        assertEquals(3, clusters.get(4, id).members.size)

        val w = withdrawals.submit(1, WithdrawalRequest(1, "repair", start, start.plusHours(1), start.minusDays(1)))
        val s = withdrawals.settlements(1, w).single().id
        withdrawals.proposeSettlement(1, s, SettlementChange("shift_date", start.plusHours(2), end.minusHours(1)))
        withdrawals.consentSettlement(1, s)
        assertTrue(withdrawals.consentSettlement(4, s))
        val moved = rentals.details(4, rental.id)
        assertEquals(listOf(1L, 2L), moved.equipmentIds)
        assertEquals(start.plusHours(2).toInstant(), moved.rental.startsAt.toInstant())
        assertEquals(3, jdbc.scalar<Int>("SELECT count(*) FROM financial_operation WHERE rental_id=?", rental.id))
    }
}
