package ru.itmo.kursach

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.exception.BusinessConflict
import ru.itmo.kursach.exception.ForbiddenOperation
import ru.itmo.kursach.repository.scalar
import ru.itmo.kursach.service.ClusterService
import ru.itmo.kursach.service.RentalService
import ru.itmo.kursach.service.WithdrawalService
import java.math.BigDecimal
import java.time.OffsetDateTime

class PostgresIntegrationTest {
    @Test
    fun `settlement must free the withdrawn resource when moving or replacing it`() = withDatabase { jdbc ->
        val offer = jdbc.prepareRentalOffer()
        val rentals = getBean(RentalService::class.java)
        val withdrawals = getBean(WithdrawalService::class.java)
        val start = OffsetDateTime.now().plusDays(3).withNano(0)
        val rental = rentals.book(2, offer, start, start.plusHours(1))
        val request = withdrawals.submit(1, WithdrawalRequest(1, "repair", start, start.plusHours(1), start.minusDays(1)))
        val id = withdrawals.settlements(1, request).single().id
        for (change in listOf(SettlementChange("shift_date", start.plusMinutes(30), start.plusHours(2)),
            SettlementChange("replace_resources", offer = offer))) {
            withdrawals.proposeSettlement(1, id, change)
            withdrawals.consentSettlement(1, id)
            assertThrows(BusinessConflict::class.java) { withdrawals.consentSettlement(2, id) }
            assertEquals(rental, rentals.get(2, rental.id))
            val settlement = withdrawals.settlement(1, id)
            assertEquals(false, settlement.tenantConfirmed)
            assertEquals(false, settlement.applied)
        }
    }

    @Test
    fun `withdrawal handles rescheduling, settlement and resource replacement`() = withDatabase { jdbc ->
        val offer = jdbc.prepareRentalOffer()
        val start = OffsetDateTime.now().plusDays(1)
        val rental = getBean(RentalService::class.java).book(2, offer, start, start.plusHours(1))
        val withdrawal = getBean(WithdrawalService::class.java)
        assertThrows(RuntimeException::class.java) {
            withdrawal.submit(2, WithdrawalRequest(1, "not owner", start, start.plusHours(1), OffsetDateTime.now().plusHours(1)))
        }
        assertEquals(0, jdbc.scalar<Int>("SELECT count(*) FROM withdrawal_request"))
        fun maintenance(from: OffsetDateTime, deadline: OffsetDateTime = OffsetDateTime.now().plusHours(2)) =
            withdrawal.submit(1, WithdrawalRequest(1, "maintenance", from, from.plusHours(1), deadline))
        val request = maintenance(start, start.minusHours(1))
        val settlement = jdbc.queryForObject("SELECT id FROM rental_settlement WHERE withdrawal_id=?",
            Long::class.java, request)!!
        withdrawal.proposeSettlement(1, settlement, SettlementChange("shift_date",
            start.plusDays(2), start.plusDays(2).plusHours(1)))
        assertEquals(false, withdrawal.consentSettlement(1, settlement))
        assertEquals(true, withdrawal.consentSettlement(2, settlement))
        assertEquals(3, jdbc.scalar<Int>("""SELECT count(*) FROM notification
            WHERE object_type='rental' AND object_id=?
              AND text IN ('Предложено урегулирование аренды','Урегулирование аренды применено')""",
            rental.id))
        assertEquals(request, withdrawal.confirm(1, request))

        val termsRequest = maintenance(start.plusDays(2))
        val termsSettlement = jdbc.queryForObject("SELECT id FROM rental_settlement WHERE withdrawal_id=?",
            Long::class.java, termsRequest)!!
        withdrawal.proposeSettlement(1, termsSettlement,
            SettlementChange("change_terms", terms = "revised terms"))
        withdrawal.consentSettlement(1, termsSettlement)
        assertEquals(true, withdrawal.consentSettlement(2, termsSettlement))
        assertEquals("revised terms", jdbc.queryForObject("SELECT accepted_terms FROM rental WHERE id=?",
            String::class.java, rental.id))
        withdrawal.cancel(1, termsRequest)

        val rescheduleRequest = maintenance(start.plusDays(10))
        withdrawal.reschedule(1, rescheduleRequest, start.plusDays(11),
            start.plusDays(11).plusHours(1), OffsetDateTime.now().plusHours(2))
        assertEquals(rescheduleRequest, withdrawal.confirm(1, rescheduleRequest))
        assertEquals("confirmed", jdbc.queryForObject("SELECT status FROM withdrawal_request WHERE id=?",
            String::class.java, rescheduleRequest))

        jdbc.addEquipment(1)
        val replacementOffer = jdbc.addOffer(2, days = 30)
        val replaceRequest = maintenance(start.plusDays(2))
        val replaceSettlement = jdbc.queryForObject("SELECT id FROM rental_settlement WHERE withdrawal_id=?",
            Long::class.java, replaceRequest)!!
        val originalCost = jdbc.queryForObject("SELECT agreed_cost FROM rental WHERE id=?",
            BigDecimal::class.java, rental.id)
        withdrawal.proposeSettlement(1, replaceSettlement,
            SettlementChange("replace_resources", offer = replacementOffer))
        withdrawal.consentSettlement(1, replaceSettlement)
        assertEquals(true, withdrawal.consentSettlement(2, replaceSettlement))
        assertEquals(originalCost, jdbc.queryForObject("SELECT agreed_cost FROM rental WHERE id=?",
            BigDecimal::class.java, rental.id))
        assertEquals(listOf(2L), jdbc.queryForList("SELECT equipment_id FROM rental_resource WHERE rental_id=?",
            Long::class.java, rental.id))
        assertEquals(replaceRequest, withdrawal.confirm(1, replaceRequest))
    }

    @Test
    fun `cluster approvals apply only to the reviewed terms and retain their original shares`() = withDatabase { jdbc ->
        jdbc.update("INSERT INTO account(login,password_hash) VALUES ('owner','test'),('member','test'),('initiator','test')")
        val start = OffsetDateTime.now().plusDays(1)
        jdbc.addEquipment(1, 2, 1, 1)
        val clusters = getBean(ClusterService::class.java)
        val nodes = listOf(
            ClusterNode(1, start, start.plusDays(2), BigDecimal(60)),
            ClusterNode(2, start, start.plusDays(2), BigDecimal(40)),
        )
        val cluster = clusters.propose(3, ClusterTerms("old responsibility", "old terms"), nodes)
        clusters.consentCreation(1, cluster)
        clusters.reviseCreation(3, cluster, ClusterTerms("revised", "revised"), nodes)
        assertEquals(0, jdbc.scalar<Int>("SELECT count(*) FROM inclusion_consent"))
        clusters.consentCreation(1, cluster)
        clusters.consentCreation(2, cluster)
        assertThrows(IllegalArgumentException::class.java) { clusters.activate(2, cluster) }
        clusters.activate(3, cluster)
        val node = clusters.proposeJoin(1, cluster, JoinRequest(ClusterNode(3, start, start.plusDays(1), BigDecimal(20)),
            mapOf(3L to BigDecimal(45), 4L to BigDecimal(35)), ClusterTerms("new", "new")))
        assertEquals("new", clusters.getJoinProposal(2, node).terms.income)
        assertEquals("proposed", clusters.getJoinProposal(1, node).status)
        assertThrows(ForbiddenOperation::class.java) {
            clusters.getJoinProposal(999, node)
        }
        assertThrows(IllegalArgumentException::class.java) { clusters.consentJoin(999, node) }
        assertEquals(0, jdbc.scalar<Int>("SELECT count(*) FROM inclusion_consent WHERE inclusion_id=?", node))
        assertEquals(false, clusters.consentJoin(1, node))
        assertEquals(true, clusters.consentJoin(2, node))
        assertEquals("active", jdbc.queryForObject("SELECT status FROM cluster_inclusion WHERE id=?",
            String::class.java, node))
        assertEquals(listOf("45.00", "35.00", "20.00"), jdbc.queryForList(
            "SELECT income_share FROM cluster_inclusion ORDER BY id", BigDecimal::class.java).map { it.toPlainString() })

        val future = start.plusHours(1)
        val shares = mapOf(3L to BigDecimal(40), 4L to BigDecimal(30), node to BigDecimal(15))
        val joining = ClusterNode(4, future, future.plusDays(2), BigDecimal(15))
        val revisedNode = clusters.proposeJoin(1, cluster, JoinRequest(joining, shares, ClusterTerms("draft", "draft")))
        clusters.consentJoin(1, revisedNode)
        clusters.reviseJoin(1, revisedNode, JoinRevision(joining.start, joining.end, joining.share,
            shares, ClusterTerms("revised", "revised")))
        assertEquals(0, jdbc.scalar<Int>("SELECT count(*) FROM inclusion_consent WHERE inclusion_id=?", revisedNode))
        val approved = clusters.getJoinProposal(1, node)
        assertEquals(20, approved.node.share.intValueExact())
        assertThrows(ForbiddenOperation::class.java) { clusters.consentJoin(3, revisedNode) }
        clusters.rejectJoin(3, revisedNode, clusters.getJoinProposal(3, revisedNode).revision)
        assertEquals("rejected", jdbc.queryForObject("SELECT status FROM cluster_inclusion WHERE id=?",
            String::class.java, revisedNode))

        val next = clusters.proposeJoin(1, cluster, JoinRequest(joining, shares, ClusterTerms("final", "final")))
        clusters.consentJoin(1, next)
        assertEquals(true, clusters.consentJoin(2, next))
        assertEquals(BigDecimal("15.00"), clusters.get(1, cluster).members.single { it.id == node }.share)
        assertEquals(approved, clusters.getJoinProposal(1, node))
        assertEquals(clusters.getJoinProposal(3, next), clusters.listJoinProposals(3, cluster).last())
        assertEquals(true, clusters.consentJoin(1, node, approved.revision))
    }
}
