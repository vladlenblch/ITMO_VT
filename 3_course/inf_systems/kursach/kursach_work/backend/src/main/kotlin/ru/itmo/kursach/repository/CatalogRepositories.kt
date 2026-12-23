package ru.itmo.kursach.repository

import java.math.BigDecimal
import java.time.OffsetDateTime
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.model.*

interface EquipmentRepository : JpaRepository<Equipment, Long>
interface OfferRepository : JpaRepository<Offer, Long>

@Repository class CatalogDataRepository(private val jdbc: JdbcTemplate) {
    private val withdrawn = """EXISTS (SELECT 1 FROM withdrawal_request w
        WHERE w.equipment_id=e.id AND w.status='confirmed'
          AND w.withdrawal_from<=now() AND coalesce(w.withdrawal_to,'infinity')>now())"""
    private val published = """FROM offer o LEFT JOIN equipment e ON e.id=o.equipment_id
        WHERE o.publication_status='published' AND EXISTS (SELECT 1 FROM availability_period a
            WHERE a.offer_id=o.id AND a.ends_at>now() AND NOT EXISTS (
                SELECT 1 FROM withdrawal_request w WHERE w.status='confirmed'
                  AND (w.equipment_id=o.equipment_id OR w.equipment_id IN
                       (SELECT equipment_id FROM cluster_inclusion WHERE cluster_id=o.cluster_id AND status='active'))
                  AND w.withdrawal_from<=greatest(a.starts_at,now()) AND coalesce(w.withdrawal_to,'infinity')>=a.ends_at))
          AND (o.equipment_id IS NULL OR (e.status='available' AND NOT $withdrawn))"""
    fun exists(actor: Long) = jdbc.scalar<Boolean>("SELECT EXISTS(SELECT 1 FROM account WHERE id=?)", actor)
    fun equipment(owner: Long?, page: Pageable) = jdbc.rows<EquipmentView>(
        """SELECT e.id,owner_id,cpu,ram_gb,gpu,video_memory_gb,storage_gb,network_mbps,software_environment,
            CASE WHEN $withdrawn THEN 'withdrawn' ELSE e.status END status
           FROM equipment e WHERE e.owner_id=coalesce(?,e.owner_id) ORDER BY e.id DESC LIMIT ? OFFSET ?""",
        owner, page.pageSize, page.offset)
    fun offers(page: Pageable) = jdbc.rows<OfferView>(
        "SELECT o.* $published ORDER BY o.published_at DESC,o.id LIMIT ? OFFSET ?",page.pageSize,page.offset)
    fun search(q: String, kind: String, page: Pageable) = jdbc.rows<CatalogItem>(
        """SELECT o.id, o.equipment_id, o.cluster_id, e.cpu, e.gpu, e.ram_gb, e.video_memory_gb,
                  e.storage_gb, e.software_environment,
                  (SELECT min(price_per_hour) FROM tariff WHERE offer_id=o.id) AS price
           $published
             AND (?='all' OR ?=CASE WHEN o.cluster_id IS NOT NULL THEN 'cluster'
                                    WHEN nullif(trim(e.gpu),'') IS NOT NULL THEN 'gpu' ELSE 'cpu' END)
             AND (? IN (o.id::text,o.cluster_id::text,e.id::text) OR
                  strpos(lower(concat_ws(' ',e.cpu,e.gpu,e.software_environment)),lower(?))>0 OR
                  EXISTS (SELECT 1 FROM cluster_inclusion i JOIN equipment n ON n.id=i.equipment_id
                      WHERE i.cluster_id=o.cluster_id AND i.status='active' AND
                        strpos(lower(concat_ws(' ',n.cpu,n.gpu,n.software_environment)),lower(?))>0))
           ORDER BY CASE WHEN ? IN (o.id::text,o.cluster_id::text,e.id::text) THEN 0 ELSE 1 END,
                    o.published_at DESC,o.id LIMIT ? OFFSET ?""", kind, kind, q, q, q, q, page.pageSize, page.offset)

    fun canPublish(node: Long, period: AvailabilityPeriod) = jdbc.scalar<Boolean>(
        """SELECT EXISTS(SELECT 1 FROM equipment WHERE id=? AND status='available' FOR SHARE)
           AND NOT EXISTS (SELECT 1 FROM withdrawal_request WHERE equipment_id=? AND status='confirmed'
             AND withdrawal_from<? AND coalesce(withdrawal_to,'infinity')>greatest(?,now()))""",
        node,node,period.end,period.start)
    fun clusterNodes(id: Long) = jdbc.rows<ClusterNode>(
        """SELECT equipment_id equipment,available_from AS start,available_to AS "end",income_share share
           FROM cluster_inclusion WHERE cluster_id=? AND status='active'""", id)
    fun cost(id: Long, start: OffsetDateTime, end: OffsetDateTime) =
        jdbc.queryForObject("SELECT rental_cost(?,?,?)", BigDecimal::class.java, id, start, end)
    fun archive(id: Long) = jdbc.update("UPDATE offer SET publication_status='withdrawn' WHERE id=? AND publication_status='published'",id)
    fun hasPending(id: Long) = jdbc.scalar<Boolean>("SELECT EXISTS(SELECT 1 FROM rental WHERE offer_id=? AND status='pending' AND starts_at>now())",id)
    fun equipmentIds(offerId: Long) = jdbc.longs(
        """SELECT COALESCE(o.equipment_id,i.equipment_id) FROM offer o
           LEFT JOIN cluster c ON c.id=o.cluster_id AND c.status='active'
           LEFT JOIN cluster_inclusion i ON i.cluster_id=c.id AND i.status='active'
           WHERE o.id=? AND o.publication_status='published'
             AND (o.equipment_id IS NOT NULL OR i.id IS NOT NULL) ORDER BY 1""", offerId)
    fun activeClusterInitiator(id: Long) = jdbc.longs(
        "SELECT initiator_id FROM cluster WHERE id=? AND status='active' FOR SHARE", id).firstOrNull()
    private data class Subject(val ownerId: Long?, val clusterId: Long?)
    fun lockOffer(id: Long, archived: Boolean = false) = with(jdbc.row<Subject>(
        """SELECT e.owner_id,o.cluster_id FROM offer o LEFT JOIN equipment e ON e.id=o.equipment_id
           WHERE o.id=? AND (o.publication_status='published' OR ?) FOR SHARE OF o""", id, archived)) {
        ownerId ?: clusterId?.let(::activeClusterInitiator)
    }
    fun schedule(id: Long, request: OfferRequest) {
        request.availability.forEach {
            jdbc.update("INSERT INTO availability_period(offer_id,starts_at,ends_at) VALUES (?,?,?)", id, it.start, it.end)
        }
        request.tariffs.forEach {
            jdbc.update("""INSERT INTO tariff(offer_id,day_of_week,time_from,time_to,price_per_hour)
                VALUES (?,?,?::time,?::time,?)""", id, it.dayOfWeek, it.timeFrom, it.timeTo, it.pricePerHour)
        }
    }
    fun details(offer: OfferView): OfferDetails {
        val nodes = jdbc.rows<EquipmentView>(
            """SELECT * FROM equipment WHERE id=? OR id IN (SELECT equipment_id FROM cluster_inclusion
               WHERE cluster_id=? AND status='active') ORDER BY id""", offer.equipmentId, offer.clusterId)
        val owner = offer.clusterId?.let { jdbc.scalar<Long>("SELECT initiator_id FROM cluster WHERE id=?", it) }
            ?: nodes.single().ownerId
        return OfferDetails(offer, owner, nodes, nodes.map { it.id },
        jdbc.rows("""SELECT starts_at AS start,ends_at AS "end" FROM availability_period WHERE offer_id=? ORDER BY starts_at""", offer.id),
        jdbc.rows("SELECT day_of_week,time_from::text,time_to::text,price_per_hour FROM tariff WHERE offer_id=? " +
            "ORDER BY day_of_week,time_from", offer.id))
    }
}

@Repository class NotificationRepository(private val jdbc: JdbcTemplate) {
    fun list(actor: Long, limit: Int, offset: Long) = jdbc.rows<NotificationView>(
        "SELECT * FROM notification WHERE account_id=? ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?", actor, limit, offset)
    fun markRead(actor: Long, id: Long) {
        jdbc.scalar<Long>("UPDATE notification SET read_at=COALESCE(read_at,now()) WHERE id=? AND account_id=? RETURNING id", id, actor)
    }
    fun notifyWithdrawal(actor: Long, rental: Long, text: String) = jdbc.update(
        "INSERT INTO notification(account_id,kind,object_type,object_id,text) VALUES (?,'withdrawal','rental',?,?)", actor, rental, text)
}
