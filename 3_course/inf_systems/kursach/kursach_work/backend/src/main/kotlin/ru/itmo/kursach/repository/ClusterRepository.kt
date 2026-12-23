package ru.itmo.kursach.repository

import java.math.BigDecimal
import java.time.OffsetDateTime
import org.springframework.jdbc.core.*
import org.springframework.stereotype.Repository
import ru.itmo.kursach.dto.*

data class StoredJoinProposal(val baseline: String, val shares: String, val terms: ClusterTerms, val version: String = "")
data class ClusterEntry(val member: ClusterMember, val proposal: StoredJoinProposal?)

@Repository class ClusterRepository(private val jdbc: JdbcTemplate) {
    private val cluster = RowMapper { rs, _ -> ClusterView(rs.getLong("id"), rs.getLong("initiator_id"),
        rs.getString("status"), ClusterTerms(rs.getString("responsibility_terms"), rs.getString("income_distribution_terms"))) }
    fun list(actor: Long, limit: Int, offset: Long) = jdbc.query(
        """SELECT c.*, (c.initiator_id=? OR bool_or(e.owner_id=?)) AS mine, bool_or(i.status='proposed') AS pending
           FROM cluster c JOIN cluster_inclusion i ON i.cluster_id=c.id JOIN equipment e ON e.id=i.equipment_id
           GROUP BY c.id HAVING c.status='active' OR c.initiator_id=? OR bool_or(e.owner_id=?)
           ORDER BY mine DESC, pending DESC, c.id DESC LIMIT ? OFFSET ?""", cluster, actor, actor, actor, actor, limit, offset)
    fun find(id: Long, lock: Boolean) = checkNotNull(jdbc.queryForObject(
        "SELECT * FROM cluster WHERE id=?" + if (lock) " FOR NO KEY UPDATE" else "", cluster, id))
    fun entries(id: Long) = jdbc.query(
        """SELECT i.id, i.equipment_id, e.owner_id, i.income_share, i.available_from, i.available_to, i.status,
           ARRAY(SELECT account_id FROM inclusion_consent WHERE inclusion_id=i.id ORDER BY account_id),
           p.baseline, p.proposed_shares, p.responsibility_terms, p.income_distribution_terms, p.xmin::text
           FROM cluster_inclusion i JOIN equipment e ON e.id=i.equipment_id
           LEFT JOIN cluster_join_proposal p ON p.inclusion_id=i.id WHERE i.cluster_id=? ORDER BY i.id""", { rs, _ ->
            val member = ClusterMember(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getBigDecimal(4),
                rs.getObject(5, OffsetDateTime::class.java), rs.getObject(6, OffsetDateTime::class.java),
                rs.getString(7), (rs.getArray(8).array as Array<*>).map { it as Long })
            val proposal = rs.getString(9)?.let { StoredJoinProposal(it, rs.getString(10), ClusterTerms(rs.getString(11), rs.getString(12)), rs.getString(13)) }
            ClusterEntry(member, proposal)
        }, id)
    fun clusterId(id: Long) = jdbc.scalar<Long>("SELECT cluster_id FROM cluster_inclusion WHERE id=?", id)
    fun owner(id: Long) = jdbc.scalar<Long>("SELECT owner_id FROM equipment WHERE id=?", id)
    fun publishedPeriod(id: Long) = jdbc.rows<AvailabilityPeriod>(
        """SELECT greatest(now(),min(a.starts_at)) AS start, max(a.ends_at) AS "end"
           FROM offer o JOIN availability_period a ON a.offer_id=o.id
           WHERE o.cluster_id=? AND o.publication_status='published' AND a.ends_at>now() GROUP BY o.cluster_id""", id).firstOrNull()
    fun notifyParticipants(id: Long, actor: Long, text: String) = jdbc.update(
        """INSERT INTO notification(account_id,kind,object_type,object_id,text)
           SELECT owner,'cluster','cluster',?,? FROM (
             SELECT e.owner_id AS owner FROM cluster_inclusion i JOIN equipment e ON e.id=i.equipment_id
             WHERE i.cluster_id=? AND i.status<>'rejected'
             UNION SELECT initiator_id FROM cluster WHERE id=?
           ) participants WHERE owner<>?""", id, text, id, id, actor)
    fun create(actor: Long, terms: ClusterTerms) = jdbc.scalar<Long>(
        "INSERT INTO cluster(initiator_id,responsibility_terms,income_distribution_terms) VALUES (?,?,?) RETURNING id",
        actor, terms.responsibility, terms.income)
    fun changeTerms(id: Long, terms: ClusterTerms, resetDraft: Boolean = false) {
        jdbc.update("UPDATE cluster SET responsibility_terms=?,income_distribution_terms=? WHERE id=?", terms.responsibility, terms.income, id)
        if (resetDraft) jdbc.update("DELETE FROM cluster_inclusion WHERE cluster_id=? AND status='proposed'", id)
    }
    fun createNode(cluster: Long, node: ClusterNode) = jdbc.scalar<Long>(
        """INSERT INTO cluster_inclusion(cluster_id,equipment_id,income_share,available_from,available_to)
           VALUES (?,?,?,?,?) RETURNING id""", cluster, node.equipment, node.share, node.start, node.end)
    fun consent(id: Long, actor: Long) = jdbc.update(
        "INSERT INTO inclusion_consent(inclusion_id,account_id) VALUES (?,?) ON CONFLICT DO NOTHING", id, actor)
    fun cancel(id: Long) {
        jdbc.update("UPDATE cluster SET status='dissolved' WHERE id=?", id)
        jdbc.update("UPDATE cluster_inclusion SET status='rejected' WHERE cluster_id=? AND status='proposed'", id)
        jdbc.update("DELETE FROM inclusion_consent WHERE inclusion_id IN (SELECT id FROM cluster_inclusion WHERE cluster_id=?)", id)
    }
    fun saveJoin(id: Long, proposal: StoredJoinProposal) = jdbc.update(
        """INSERT INTO cluster_join_proposal(inclusion_id,baseline,proposed_shares,responsibility_terms,income_distribution_terms)
           VALUES (?,?,?,?,?) ON CONFLICT (inclusion_id) DO UPDATE SET baseline=EXCLUDED.baseline,
           proposed_shares=EXCLUDED.proposed_shares,responsibility_terms=EXCLUDED.responsibility_terms,
           income_distribution_terms=EXCLUDED.income_distribution_terms""",
        id, proposal.baseline, proposal.shares, proposal.terms.responsibility, proposal.terms.income)
    fun reviseNode(id: Long, node: ClusterNode) {
        jdbc.update("UPDATE cluster_inclusion SET available_from=?,available_to=?,income_share=?,status='proposed' WHERE id=?",
            node.start, node.end, node.share, id)
        jdbc.update("DELETE FROM inclusion_consent WHERE inclusion_id=?", id)
    }
    fun updateShare(id: Long, amount: BigDecimal) = jdbc.update("UPDATE cluster_inclusion SET income_share=? WHERE id=?", amount, id)
    fun reject(id: Long) {
        jdbc.update("UPDATE cluster_inclusion SET status='rejected' WHERE id=?", id)
        jdbc.update("DELETE FROM inclusion_consent WHERE inclusion_id=?", id)
    }
}
