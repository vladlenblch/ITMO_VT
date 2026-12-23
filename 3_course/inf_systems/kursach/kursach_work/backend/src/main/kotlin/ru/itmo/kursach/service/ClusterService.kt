package ru.itmo.kursach.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.OffsetDateTime
import java.util.HexFormat
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.exception.*
import ru.itmo.kursach.repository.*

private data class MemberSnapshot(val id: Long, val equipment: Long, val owner: Long, val share: BigDecimal)
private data class ClusterBaseline(val members: List<MemberSnapshot>, val terms: ClusterTerms)
private class ClusterState(val row: ClusterView, val entries: List<ClusterEntry>) {
    val members = entries.map { it.member }
    val active = members.filter { it.status == "active" }
    val owners = active.map { it.owner }.toSet()
    val baseline = ClusterBaseline(active.map { MemberSnapshot(it.id, it.equipment, it.owner, it.share) }, row.terms)
    fun entry(id: Long) = entries.find { it.member.id == id } ?: throw MissingObject("Заявка на присоединение не найдена")
    fun checkAccess(actor: Long) = requireParticipant(row.status == "active" || row.initiatorId == actor || members.any { it.owner == actor })
    fun canReview(actor: Long, member: ClusterMember) = actor == row.initiatorId || actor == member.owner || actor in owners
}

@Service @Transactional
class ClusterService(private val clusters: ClusterRepository, private val operations: DatabaseOperations, private val json: ObjectMapper) {
    private fun load(id: Long, requiredStatus: String? = null, lock: Boolean = requiredStatus != null): ClusterState {
        val row = clusters.find(id, lock)
        ensure(requiredStatus == null || row.status == requiredStatus) { "Состояние кластера изменилось. Обновите список." }
        return ClusterState(row, clusters.entries(id))
    }
    private fun validate(terms: ClusterTerms, shares: Collection<BigDecimal>) {
        require(terms.responsibility.isNotBlank() && terms.income.isNotBlank()) { "Заполните условия участия" }
        require(shares.all { it.signum() > 0 && it.stripTrailingZeros().scale() <= 2 }) { "Укажите положительные доли с точностью до сотых" }
        require(shares.sumOf { it }.compareTo(BigDecimal(100)) == 0) { "Сумма долей должна составлять 100 %" }
    }
    private fun checkWindow(start: OffsetDateTime, end: OffsetDateTime) {
        require(start.isBefore(end) && end.isAfter(OffsetDateTime.now())) { "У всех узлов должен быть общий период в будущем" }
    }
    private fun checkFree(node: ClusterNode) = with(node) {
        ensure(operations.isFree(equipment, maxOf(OffsetDateTime.now(), start), end)) { "Узел №$equipment недоступен на выбранный период" }
    }
    fun propose(actor: Long, terms: ClusterTerms, nodes: List<ClusterNode>, cluster: Long? = null): Long {
        if (cluster != null) requireParticipant(load(cluster, "proposed").row.initiatorId == actor)
        require(nodes.size >= 2 && nodes.distinctBy { it.equipment }.size == nodes.size) { "Нужны минимум два узла без повторов" }
        validate(terms, nodes.map { it.share })
        checkWindow(nodes.maxOf { it.start }, nodes.minOf { it.end })
        nodes.forEach(::checkFree)
        val id = cluster ?: clusters.create(actor, terms)
        if (cluster != null) clusters.changeTerms(cluster, terms, resetDraft = true)
        nodes.forEach { clusters.createNode(id, it) }
        clusters.notifyParticipants(id, actor, "Предложен состав кластера. Проверьте доли и условия.")
        return id
    }
    fun reviseCreation(actor: Long, cluster: Long, terms: ClusterTerms, nodes: List<ClusterNode>) =
        get(actor, propose(actor, terms, nodes, cluster))
    fun consentCreation(actor: Long, cluster: Long, revision: String? = null) = with(load(cluster, "proposed")) {
        val own = members.filter { it.owner == actor && it.status == "proposed" }
        requireParticipant(own.isNotEmpty())
        ensure(revision == null || revision == draftRevision(this)) { "Состав изменился. Откройте кластер заново." }
        own.forEach { clusters.consent(it.id, actor) }
        get(actor, cluster)
    }
    fun cancelCreation(actor: Long, cluster: Long, revision: String? = null) = with(load(cluster, "proposed")) {
        requireParticipant(row.initiatorId == actor || members.any { it.owner == actor && it.status == "proposed" })
        ensure(revision == null || revision == draftRevision(this)) { "Состав изменился. Откройте кластер заново." }
        clusters.notifyParticipants(cluster, actor, "Создание кластера отменено")
        clusters.cancel(cluster)
        get(actor, cluster)
    }
    fun activate(actor: Long, cluster: Long) = with(load(cluster, lock = true)) {
        requireParticipant(row.initiatorId == actor, "Активировать кластер может только инициатор")
        if (row.status != "active") {
            ensure(row.status == "proposed" && members.size >= 2) { "Проект кластера уже закрыт или неполон" }
            checkWindow(members.maxOf { it.start }, members.minOf { it.end })
            operations.activateCluster(cluster)
            clusters.notifyParticipants(cluster, actor, "Кластер активирован")
        }
        get(actor, cluster)
    }
    private fun draftRevision(state: ClusterState) = proposalRevision(json.writeValueAsString(state.row.terms),
        json.writeValueAsString(state.members.map { it.copy(consents = emptyList()) }))
    fun list(actor: Long, paging: Paging) = clusters.list(actor, paging.limit, paging.request().offset)
    fun get(actor: Long, cluster: Long) = with(load(cluster)) {
        checkAccess(actor)
        val live = row.status == "active"
        ClusterDetails(row, if (live) active else members, if (row.status == "proposed") draftRevision(this) else null,
            live && members.any { it.status == "proposed" }, if (live) clusters.publishedPeriod(cluster) else null, visibleJoins(actor))
    }

    private fun ClusterState.checkJoin(node: ClusterNode) {
        checkWindow(maxOf(node.start, active.maxOf { it.start }), minOf(node.end, active.minOf { it.end }))
        clusters.publishedPeriod(row.id)?.let {
            ensure(!node.start.isAfter(it.start) && !node.end.isBefore(it.end)) { "Узел должен покрывать оставшееся расписание кластера" }
        }
        checkFree(node)
    }
    private fun ClusterState.saveJoin(actor: Long, node: ClusterNode, shares: Map<Long, BigDecimal>, terms: ClusterTerms, existing: Long?): Long {
        require(shares.keys == active.map { it.id }.toSet()) { "Укажите новые доли для всех узлов кластера" }
        validate(terms, shares.values + node.share)
        checkJoin(node)
        val id = existing ?: clusters.createNode(row.id, node)
        if (existing != null) clusters.reviseNode(id, node)
        clusters.saveJoin(id, StoredJoinProposal(json.writeValueAsString(baseline), json.writeValueAsString(shares), terms))
        clusters.notifyParticipants(row.id, actor, "Предложен узел №${node.equipment}. Проверьте новые доли.")
        return id
    }
    fun proposeJoin(actor: Long, cluster: Long, request: JoinRequest) = with(load(cluster, "active")) {
        val equipment = request.node.equipment
        requireParticipant(clusters.owner(equipment) == actor, "Можно предложить только свой узел")
        ensure(members.none { it.status == "proposed" }) { "Сначала завершите текущее согласование" }
        val existing = members.find { it.equipment == equipment }
        ensure(existing == null || existing.status == "rejected") { "Узел уже входит в кластер" }
        saveJoin(actor, request.node, request.shares, request.terms, existing?.id)
    }
    private fun pending(actor: Long, id: Long, revision: String?, editing: Boolean) = with(load(clusters.clusterId(id), "active")) {
        val entry = entry(id)
        if (editing) requireParticipant(entry.member.owner == actor, "Изменить заявку может только владелец нового узла")
        else requireParticipant(canReview(actor, entry.member))
        ensure(entry.member.status == "proposed") { "Согласование уже завершено" }
        ensure(revision == null || proposal(row.id, entry).revision == revision) { "Заявка изменилась. Откройте её заново." }
        this to entry.member
    }
    fun reviseJoin(actor: Long, id: Long, request: JoinRevision) = with(request) {
        val (state, member) = pending(actor, id, revision, editing = true)
        state.saveJoin(actor, ClusterNode(member.equipment, start, end, share), shares, terms, id)
        getJoinProposal(actor, id)
    }
    fun rejectJoin(actor: Long, id: Long, revision: String) {
        val (state, member) = pending(actor, id, revision, editing = false)
        clusters.notifyParticipants(state.row.id, actor, "Присоединение узла №${member.equipment} отклонено")
        clusters.reject(id)
    }
    private fun proposal(cluster: Long, entry: ClusterEntry, expected: ClusterBaseline? = null): JoinProposal {
        val member = entry.member
        val stored = entry.proposal ?: throw MissingObject("Заявка на присоединение не найдена")
        val original = json.readValue<ClusterBaseline>(stored.baseline)
        ensure(expected == null || original == expected) { "Proposal is stale" }
        val owners = original.members.map { it.owner }.toSet() + member.owner
        val shares = json.readValue<Map<Long, BigDecimal>>(stored.shares)
        // Later joins redistribute active shares. Keep the approved proposal at its original 100%.
        val share = if (member.status == "active") (BigDecimal(100) - shares.values.sumOf { it }).setScale(2) else member.share
        val node = ClusterNode(member.equipment, member.start, member.end, share)
        // Версия строки заявки меняется при повторной подаче, но не при записи согласий.
        val revision = proposalRevision(stored.version, json.writeValueAsString(node), stored.baseline, stored.shares, json.writeValueAsString(stored.terms))
        return JoinProposal(member.id, cluster, node, shares, stored.terms, member.status,
            owners.sorted(), member.consents, revision, member.owner)
    }
    fun getJoinProposal(actor: Long, id: Long) = with(load(clusters.clusterId(id))) {
        val entry = entry(id)
        requireParticipant(canReview(actor, entry.member), "Эту заявку видят только участники кластера")
        proposal(row.id, entry)
    }
    private fun ClusterState.visibleJoins(actor: Long) =
        entries.filter { it.proposal != null && canReview(actor, it.member) }.map { proposal(row.id, it) }
    fun listJoinProposals(actor: Long, cluster: Long) = get(actor, cluster).joins
    fun consentJoin(actor: Long, id: Long, revision: String? = null): Boolean {
        val state = load(clusters.clusterId(id), "active")
        val entry = state.entry(id)
        val join = proposal(state.row.id, entry, state.baseline.takeIf { entry.member.status == "proposed" })
        requireParticipant(actor in join.requiredOwners, "Согласие дают владельцы узлов")
        ensure(revision == null || revision == join.revision) { "Заявка изменилась. Откройте её заново." }
        if (join.status == "active") return true
        ensure(join.status == "proposed")
        require(join.shares.keys == state.active.map { it.id }.toSet())
        validate(join.terms, join.shares.values + join.node.share)
        clusters.consent(id, actor)
        if (!(join.consents + actor).containsAll(join.requiredOwners)) return false
        state.checkJoin(join.node)
        join.shares.forEach { (member, share) -> clusters.updateShare(member, share) }
        clusters.changeTerms(state.row.id, join.terms)
        operations.joinCluster(id, entry.member.owner)
        clusters.notifyParticipants(state.row.id, actor, "Узел №${join.node.equipment} присоединился к кластеру")
        return true
    }
}

internal fun proposalRevision(vararg values: String): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(values.joinToString("\u0000").toByteArray()))
