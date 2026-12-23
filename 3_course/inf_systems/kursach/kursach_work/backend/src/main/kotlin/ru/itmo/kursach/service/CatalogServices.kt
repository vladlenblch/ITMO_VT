package ru.itmo.kursach.service

import java.time.*
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.exception.*
import ru.itmo.kursach.model.*
import ru.itmo.kursach.repository.*

@Service class NotificationService(private val notifications: NotificationRepository) {
    fun list(actor: Long, paging: Paging) = notifications.list(actor, paging.limit, paging.request().offset)
    fun markRead(actor: Long, id: Long) = notifications.markRead(actor, id)
}

@Service @Transactional
class CatalogService(private val equipment: EquipmentRepository, private val offers: OfferRepository,
                     private val catalog: CatalogDataRepository, private val operations: DatabaseOperations) {
    private fun Equipment.view() = EquipmentView(checkNotNull(id), ownerId, cpu, ramGb, gpu, videoMemoryGb,
        storageGb, networkMbps, softwareEnvironment, status)
    private fun Offer.view() = OfferView(checkNotNull(id), equipmentId, clusterId, timezone, publicationStatus)

    fun checkAccount(id: Long) {
        if (!catalog.exists(id)) throw MissingObject("Участник №$id не найден")
    }
    fun registerEquipment(actor: Long, request: EquipmentRequest) = with(request) {
        checkAccount(actor)
        val card = gpu?.trim()?.ifEmpty { null }
        require(cpu.isNotBlank() && softwareEnvironment.isNotBlank()) { "Укажите процессор и программную среду" }
        require(cpu.length<=128 && (card?.length ?: 0)<=128 && softwareEnvironment.length<=255) { "Сократите описание оборудования" }
        require(ramGb>0 && storageGb>0 && networkMbps>0) { "Память, диск и скорость сети должны быть положительными" }
        require(card == null || (videoMemoryGb ?: 0)>0) { "Укажите объём видеопамяти" }
        equipment.saveAndFlush(Equipment(actor, cpu.trim(), ramGb, card, videoMemoryGb.takeIf { card!=null },
            storageGb, networkMbps, softwareEnvironment.trim())).view()
    }
    fun equipment(owner: Long?, paging: Paging) = catalog.equipment(owner, paging.request())
    fun offers(paging: Paging) = catalog.offers(paging.request())
    fun search(q: String, kind: String, paging: Paging): List<CatalogItem> {
        require(kind in setOf("all", "cpu", "gpu", "cluster")) { "Неизвестный фильтр оборудования" }
        return catalog.search(q.trim(), kind, paging.request())
    }
    private fun published(id: Long) = offers.findByIdOrNull(id)?.takeIf { it.publicationStatus == "published" }
        ?: throw MissingObject("Предложение не опубликовано")
    fun offer(id: Long) = catalog.details(published(id).view())
    fun availability(id: Long, start: OffsetDateTime, end: OffsetDateTime, actor: Long? = null): AvailabilityView {
        require(start.isBefore(end) && start.isAfter(OffsetDateTime.now())) { "Выберите будущий период с окончанием позже начала" }
        if (actor!=null) checkAccount(actor)
        val owner = catalog.lockOffer(id)
        val ids = catalog.equipmentIds(id)
        fun no(reason: String) = AvailabilityView(id,false,reason)
        if (actor!=null && actor==owner) return no("Это ваше предложение")
        if (ids.isEmpty() || ids.any { !operations.isAvailable(it, start, end, id) })
            return no("Период недоступен. Выберите другие даты")
        val cost = catalog.cost(id,start,end) ?: return no("Тариф не покрывает весь период")
        if (cost.signum()<=0) return no("Стоимость меньше копейки. Увеличьте период")
        return AvailabilityView(id,true,cost=cost,deposit=actor?.let { operations.deposit(it,"tenant",cost) },equipmentIds=ids)
    }

    fun withdraw(actor: Long, id: Long) {
        requireParticipant(catalog.lockOffer(id)==actor)
        ensure(!catalog.hasPending(id)) { "Сначала обработайте ожидающие аренды" }
        ensure(catalog.archive(id)==1) { "Публикация уже снята" }
    }
    fun revise(actor: Long, id: Long, request: OfferRequest): OfferDetails {
        val old = published(id)
        require(old.equipmentId==request.equipmentId && old.clusterId==request.clusterId) { "Нельзя менять объект предложения" }
        withdraw(actor,id)
        return publishOffer(actor,request)
    }
    fun publishOffer(actor: Long, request: OfferRequest) = with(request) {
        require((equipmentId == null) != (clusterId == null)) { "Выберите один узел или кластер" }
        require(availability.isNotEmpty() && tariffs.isNotEmpty()) { "Добавьте период и тариф" }
        require(availability.all { it.start.isBefore(it.end) && it.end.isAfter(OffsetDateTime.now()) }) { "Проверьте начало и окончание публикации" }
        val nodes = if (equipmentId != null) {
            val item = equipment.findByIdOrNull(equipmentId) ?: throw MissingObject("Узел не найден")
            requireParticipant(item.ownerId == actor)
            listOf(equipmentId)
        } else {
            val owner = catalog.activeClusterInitiator(requireNotNull(clusterId)) ?: throw MissingObject("Активный кластер не найден")
            requireParticipant(owner == actor, "Публикация доступна только инициатору")
            val members = catalog.clusterNodes(clusterId)
            require(members.size>=2 && availability.all { a -> members.all {
                !a.start.isBefore(it.start) && !a.end.isAfter(it.end)
            } }) { "Период публикации должен входить в расписание каждого узла кластера" }
            members.map { it.equipment }
        }
        ensure(nodes.sorted().all { node -> availability.all { catalog.canPublish(node,it) } }) { "Узел недоступен или выведен на этот период" }
        require(availability.sortedBy { it.start.toInstant() }.zipWithNext().none { (a, b) -> a.end.isAfter(b.start) }) { "Периоды публикации пересекаются" }
        tariffs.groupBy { it.dayOfWeek }.values.forEach { day ->
            require(day.all { it.dayOfWeek in 1..7 && it.pricePerHour.signum()>0 && it.pricePerHour.stripTrailingZeros().scale() <= 2 }) {
                "Укажите день от 1 до 7 и положительную ставку с точностью до копеек"
            }
            val spans = day.map { boundary(it.timeFrom) to boundary(it.timeTo) }.sortedBy { it.first }
            require(spans.all { it.first < it.second } && spans.zipWithNext().all { (a, b) -> a.second <= b.first }) { "Проверьте границы тарифов и пересечения" }
        }
        val offer = offers.saveAndFlush(Offer(equipmentId, clusterId, ZoneId.of(timezone).id, "published", OffsetDateTime.now())).view()
        catalog.schedule(offer.id, request)
        catalog.details(offer)
    }
    private fun boundary(time: String) =
        if (time == "24:00" || time == "24:00:00") Duration.ofDays(1).toNanos() else LocalTime.parse(time).toNanoOfDay()
}
