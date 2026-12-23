package ru.itmo.kursach.repository

import java.time.OffsetDateTime
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.model.*

interface RentalRepository : JpaRepository<Rental, Long> {
    fun findAllByTenantId(tenantId: Long, pageable: Pageable): List<Rental>
    fun findAllByProviderId(providerId: Long, pageable: Pageable): List<Rental>
    fun findAllByTenantIdOrProviderId(tenantId: Long, providerId: Long, pageable: Pageable): List<Rental>
}

@Repository class RentalDataRepository(private val jdbc: JdbcTemplate) {
    fun insurance(id: Long) = jdbc.queryForList(
        "SELECT agreement_text FROM insurance_agreement WHERE rental_id=? AND provider_signed_at IS NULL", String::class.java, id).firstOrNull()
    fun signInsurance(id: Long) = jdbc.update(
        "UPDATE insurance_agreement SET provider_signed_at=now() WHERE rental_id=? AND provider_signed_at IS NULL", id)
    fun equipmentIds(id: Long) = jdbc.longs("SELECT equipment_id FROM rental_resource WHERE rental_id=? ORDER BY equipment_id", id)
    fun financialOperations(id: Long, actor: Long) = jdbc.rows<FinancialOperation>(
        "SELECT *,operation_type AS type FROM financial_operation WHERE rental_id=? AND account_id=? ORDER BY id", id, actor)
    fun deposits(id: Long, actor: Long) = jdbc.rows<DepositView>(
        "SELECT id,party,amount,status FROM deposit WHERE rental_id=? AND account_id=? ORDER BY id", id, actor)
}

data class SettlementRecord(val id: Long, val withdrawalId: Long, val rentalId: Long, val providerId: Long,
    val tenantId: Long, val equipmentOwnerId: Long, val withdrawalStatus: String, val deadline: OffsetDateTime,
    val details: String?, val tenantConfirmed: Boolean, val providerConfirmed: Boolean,
    val offerId: Long, val startsAt: OffsetDateTime, val endsAt: OffsetDateTime, val conflicting: Boolean)

@Repository class WithdrawalRepository(private val jdbc: JdbcTemplate) {
    private val requests = """SELECT w.*, withdrawal_from AS "from", withdrawal_to AS "to" FROM withdrawal_request w"""
    private val overlap = """r.status IN ('confirmed','active') AND r.ends_at > w.withdrawal_from
        AND r.starts_at < COALESCE(w.withdrawal_to,'infinity'::timestamptz)"""
    private val settlements = """SELECT s.*, s.response_deadline AS deadline, s.settlement_details AS details,
        w.provider_id AS equipment_owner_id, w.status AS withdrawal_status, r.provider_id, r.tenant_id,
        $overlap AND EXISTS (SELECT 1 FROM rental_resource rr
            WHERE rr.equipment_id=w.equipment_id AND rr.rental_id=r.id) AS conflicting,
        r.offer_id, r.starts_at, r.ends_at FROM rental_settlement s JOIN withdrawal_request w ON w.id=s.withdrawal_id
        JOIN rental r ON r.id=s.rental_id"""
    private val conflicts = """FROM withdrawal_request w JOIN rental_resource rr ON rr.equipment_id=w.equipment_id
        JOIN rental r ON r.id=rr.rental_id WHERE w.id=? AND $overlap"""

    fun list(actor: Long, limit: Int, offset: Long) = jdbc.rows<WithdrawalView>(
        """$requests WHERE w.provider_id=? OR EXISTS (SELECT 1 FROM rental_settlement s JOIN rental r ON r.id=s.rental_id
           WHERE s.withdrawal_id=w.id AND ? IN (r.tenant_id,r.provider_id)) ORDER BY w.id DESC LIMIT ? OFFSET ?""", actor, actor, limit, offset)
    fun find(id: Long, lock: Boolean = false) =
        jdbc.row<WithdrawalView>("$requests WHERE w.id=?" + if (lock) " FOR UPDATE" else "", id)
    fun settlements(id: Long) = jdbc.rows<SettlementRecord>("$settlements WHERE s.withdrawal_id=? ORDER BY s.id", id)
    fun settlement(id: Long, lock: Boolean = false) =
        jdbc.row<SettlementRecord>("$settlements WHERE s.id=?" + if (lock) " FOR UPDATE OF w,s" else "", id)
    fun lockEquipment(id: Long) = jdbc.scalar<Long>("SELECT owner_id FROM equipment WHERE id=? FOR UPDATE", id)
    fun hasConflicts(id: Long, rental: Long? = null) =
        jdbc.scalar<Boolean>("SELECT EXISTS (SELECT 1 $conflicts AND r.id=COALESCE(?,r.id))", id, rental)
    fun renewConflicts(id: Long, deadline: OffsetDateTime) = jdbc.longs(
        """INSERT INTO rental_settlement(withdrawal_id,rental_id,response_deadline) SELECT w.id,r.id,? $conflicts
            ON CONFLICT (withdrawal_id,rental_id) DO UPDATE SET response_deadline=excluded.response_deadline,
                resolution=NULL, settlement_details=NULL, tenant_confirmed=false, provider_confirmed=false
            WHERE rental_settlement.response_deadline <= now() RETURNING id""", deadline, id).toSet()
    fun reschedule(id: Long, from: OffsetDateTime, to: OffsetDateTime?) {
        jdbc.update("UPDATE withdrawal_request SET withdrawal_from=?,withdrawal_to=? WHERE id=?", from, to, id)
        jdbc.update("DELETE FROM rental_settlement WHERE withdrawal_id=?", id)
    }
    fun cancel(id: Long) = jdbc.update("UPDATE withdrawal_request SET status='cancelled' WHERE id=?", id)
    fun notifyConfirmed(actor: Long, id: Long) = jdbc.update(
        """INSERT INTO notification(account_id,kind,object_type,object_id,text)
           VALUES (?,'withdrawal','withdrawal_request',?,'Вывод оборудования подтверждён')""", actor, id)
    fun save(id: Long, kind: String, details: String, tenant: Boolean = false, provider: Boolean = false) =
        jdbc.update("""UPDATE rental_settlement SET resolution=?,settlement_details=?,tenant_confirmed=?,provider_confirmed=?
            WHERE id=?""", kind, details, tenant, provider, id)

    fun snapshot(id: Long) = jdbc.scalar<String>(
        """SELECT jsonb_build_array(to_jsonb(r), (SELECT array_agg(equipment_id ORDER BY equipment_id)
           FROM rental_resource WHERE rental_id=r.id))::text FROM rental r WHERE id=?""", id)
    fun lockRental(id: Long) = jdbc.scalar<String>("SELECT status FROM rental WHERE id=? FOR UPDATE", id)
    fun available(equipment: Long, offer: Long, rent: SettlementRecord) =
        jdbc.scalar<Boolean>("SELECT is_equipment_available(?,?,?,?,?)", equipment, rent.startsAt, rent.endsAt, rent.rentalId, offer)
    fun updateRental(id: Long, offer: Long, start: OffsetDateTime, end: OffsetDateTime, terms: String?) =
        jdbc.update("""UPDATE rental SET status='confirmed',offer_id=?,starts_at=?,ends_at=?,
            accepted_terms=COALESCE(?,accepted_terms) WHERE id=?""", offer, start, end, terms, id)
    fun replaceResources(id: Long, resources: List<Long>) {
        jdbc.update("DELETE FROM rental_resource WHERE rental_id=?", id)
        resources.forEach { jdbc.update("INSERT INTO rental_resource(rental_id,equipment_id) VALUES (?,?)", id, it) }
    }
    fun restoreActiveStatus(id: Long) = jdbc.update(
        """UPDATE rental SET status=CASE WHEN now()>=starts_at AND now()<ends_at THEN 'active' ELSE 'confirmed' END,
           access_revoked_at=CASE WHEN (now()<starts_at OR now()>=ends_at) AND access_granted_at IS NOT NULL
           THEN now() ELSE access_revoked_at END WHERE id=?""", id)
}
