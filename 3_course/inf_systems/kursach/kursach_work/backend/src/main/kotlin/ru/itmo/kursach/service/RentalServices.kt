package ru.itmo.kursach.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import java.time.OffsetDateTime
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.exception.*
import ru.itmo.kursach.model.Rental
import ru.itmo.kursach.repository.*

@Service @Transactional
class RentalService(private val rentals: RentalRepository, private val operations: DatabaseOperations,
                    private val data: RentalDataRepository) {
    private fun Rental.view(): RentalView {
        if (!startsAt.isBefore(endsAt) || agreedCost.signum() < 0 || tenantId == providerId ||
            status !in setOf("pending", "confirmed", "active", "completed", "cancelled")) throw InvalidStoredRental(id)
        return RentalView(id, status, agreedCost, offerId, tenantId, providerId, startsAt, endsAt, acceptedTerms)
    }

    private fun load(id: Long) = rentals.findByIdOrNull(id)?.view() ?: throw MissingObject("Rental $id not found")

    fun book(actor: Long, offer: Long, start: OffsetDateTime, end: OffsetDateTime, acceptedTerms: Boolean = true, quote: BookingRequest? = null): RentalView {
        if (!acceptedTerms) throw InvalidBooking("Примите условия аренды")
        if (start.isBefore(OffsetDateTime.now()) || !start.isBefore(end)) throw InvalidBooking("Выберите будущий период аренды")
        val item = load(operations.rent(offer, actor, start, end))
        if (quote != null) {
            val deposit = quote.expectedDeposit
            ensure((quote.expectedCost == null || item.cost.compareTo(quote.expectedCost) == 0) &&
                (deposit == null || data.deposits(item.id, actor).single().amount.compareTo(deposit) == 0) &&
                (quote.equipmentIds == null || quote.equipmentIds == data.equipmentIds(item.id))) {
                "Состав, цена или залог изменились. Проверьте период заново"
            }
        }
        return item
    }

    fun confirm(actor: Long, id: Long, acceptInsurance: Boolean = false) = with(load(id)) {
        requireParticipant(actor == providerId, "Only the provider can confirm the rental")
        ensure(status == "confirmed" || status == "pending")
        if (status == "confirmed") return@with this
        if (data.insurance(id) != null) {
            require(acceptInsurance) { "Подтвердите условия страхования" }
            data.signInsurance(id)
        }
        load(operations.rent(offerId, tenantId, startsAt, endsAt, id))
    }

    fun list(actor: Long, paging: Paging, role: String? = null) = when (role) {
        "tenant" -> rentals.findAllByTenantId(actor, paging.request())
        "provider" -> rentals.findAllByProviderId(actor, paging.request())
        null -> rentals.findAllByTenantIdOrProviderId(actor, actor, paging.request())
        else -> throw IllegalArgumentException("Выберите роль арендатора или провайдера")
    }.map { it.view() }

    fun get(actor: Long, id: Long) = load(id).also {
        requireParticipant(actor == it.tenantId || actor == it.providerId, "Rental is private")
    }

    fun details(actor: Long, id: Long) = with(get(actor, id)) {
        val pending = status == "pending" && actor == providerId
        RentalDetails(this, data.equipmentIds(id), data.deposits(id, actor), data.financialOperations(id, actor),
            if (pending) data.insurance(id) else null, if (pending) operations.deposit(actor, "provider", cost) else null)
    }

    fun financialOperations(actor: Long, id: Long) = data.financialOperations(get(actor, id).id, actor)
}

@ConditionalOnWebApplication
@Service class RentalClock(private val jdbc: JdbcTemplate) {
    @Scheduled(fixedDelay = 60000)
    fun refresh() { jdbc.execute("SELECT refresh_rentals()") }
}

@Service @Transactional
class WithdrawalService(private val withdrawals: WithdrawalRepository, private val rentalData: RentalDataRepository,
    private val catalog: CatalogDataRepository, private val operations: DatabaseOperations,
    private val notifications: NotificationRepository, private val json: ObjectMapper) {
    private data class Proposal(val change: SettlementChange, val baseline: String, val applied: Boolean = false, val version: Int = 1)

    private fun Proposal.revision(deadline: OffsetDateTime) = proposalRevision(baseline, json.writeValueAsString(change), deadline.toInstant().toString())

    private fun SettlementRecord.proposal() = details?.let { json.readValue<Proposal>(it) }

    private fun SettlementRecord.visibleTo(actor: Long) = actor == tenantId || actor == providerId || actor == equipmentOwnerId

    private fun SettlementRecord.view(proposal: Proposal? = proposal()) =
        SettlementView(id, withdrawalId, rentalId, providerId, tenantId, deadline, proposal?.change,
            tenantConfirmed, providerConfirmed, proposal?.applied ?: false, proposal?.revision(deadline), conflicting)

    fun list(actor: Long, paging: Paging) = withdrawals.list(actor, paging.limit, paging.request().offset)

    fun get(actor: Long, request: Long) = withdrawals.find(request).also {
        requireParticipant(actor == it.providerId || withdrawals.settlements(request).any { row -> row.visibleTo(actor) })
    }

    fun settlements(actor: Long, request: Long) = withdrawals.settlements(request).filter { it.visibleTo(actor) }.also {
        requireParticipant(it.isNotEmpty() || actor == withdrawals.find(request).providerId)
    }.map { it.view() }

    fun settlement(actor: Long, id: Long) = withdrawals.settlement(id).also { requireParticipant(it.visibleTo(actor)) }.view()

    private fun SettlementRecord.notify(account: Long, text: String) = notifications.notifyWithdrawal(account, rentalId, text)

    private fun SettlementRecord.notifyAffected(text: String? = null, initial: Boolean = false) {
        if (!initial && tenantId != equipmentOwnerId) notify(tenantId, text ?: "Оборудование планируется вывести из эксплуатации")
        if (providerId != equipmentOwnerId) notify(providerId, text ?: "Узел кластера планируется вывести из эксплуатации")
    }

    private fun checkPeriod(from: OffsetDateTime, to: OffsetDateTime?, deadline: OffsetDateTime) {
        require(from.isAfter(OffsetDateTime.now())) { "Выберите будущее время начала вывода" }
        require(to == null || from.isBefore(to)) { "Окончание вывода должно быть позже начала" }
        require(deadline.isAfter(OffsetDateTime.now())) { "Укажите будущий срок согласования" }
    }

    fun submit(actor: Long, request: WithdrawalRequest) = with(request) {
        require(reason.isNotBlank()) { "Укажите причину вывода" }
        checkPeriod(from, to, deadline)
        requireParticipant(withdrawals.lockEquipment(equipmentId) == actor, "Вывести можно только свой узел")
        operations.withdraw(equipmentId, actor, reason, from, to, deadline).also { id ->
            withdrawals.settlements(id).forEach { it.notifyAffected(initial = true) }
        }
    }

    private fun open(actor: Long, id: Long) = withdrawals.find(id, lock = true).also {
        requireParticipant(actor == it.providerId, "Изменять заявку может только владелец узла")
        ensure(it.status == "submitted") { "Заявка уже закрыта" }
        withdrawals.lockEquipment(it.equipmentId)
    }

    fun reschedule(actor: Long, request: Long, from: OffsetDateTime, to: OffsetDateTime?, deadline: OffsetDateTime): WithdrawalView {
        checkPeriod(from, to, deadline)
        open(actor, request)
        val rows = withdrawals.settlements(request)
        ensure(rows.none { it.conflicting && it.deadline.isAfter(OffsetDateTime.now()) && it.proposal()?.applied == false }) {
            "Сначала завершите текущее согласование"
        }
        rows.forEach { it.notifyAffected("Срок вывода оборудования изменён") }
        withdrawals.reschedule(request, from, to)
        withdrawals.renewConflicts(request, deadline)
        val notified = rows.map { it.rentalId }.toSet()
        withdrawals.settlements(request).filter { it.rentalId !in notified }.forEach { it.notifyAffected() }
        return withdrawals.find(request)
    }

    fun refreshSettlements(actor: Long, request: Long, deadline: OffsetDateTime): List<SettlementView> {
        open(actor, request)
        require(deadline.isAfter(OffsetDateTime.now())) { "Укажите будущий срок согласования" }
        val changed = withdrawals.renewConflicts(request, deadline)
        return withdrawals.settlements(request).map {
            if (it.id in changed) it.notifyAffected("Требуется согласование вывода оборудования")
            it.view()
        }
    }

    fun cancel(actor: Long, request: Long) = with(open(actor, request)) {
        withdrawals.cancel(request)
        withdrawals.settlements(request).forEach { it.notifyAffected("Заявка на вывод оборудования отменена") }
        copy(status = "cancelled")
    }

    fun confirm(actor: Long, request: Long) = with(open(actor, request)) {
        ensure(to == null || to.isAfter(OffsetDateTime.now())) { "Период вывода истёк. Перенесите его" }
        ensure(!withdrawals.hasConflicts(request)) { "Узел занят. Проверьте конфликты и согласуйте перенос или замену" }
        operations.withdraw(equipmentId, actor, reason, from, to, null, request).also {
            withdrawals.notifyConfirmed(actor, request)
            withdrawals.settlements(request).forEach { row -> row.notifyAffected("Вывод оборудования подтверждён") }
        }
    }

    private fun SettlementRecord.checkOpen() {
        ensure(withdrawalStatus == "submitted" && conflicting) { "Эта аренда больше не требует согласования" }
        ensure(deadline.isAfter(OffsetDateTime.now())) { "Срок истёк. Владелец узла может продлить согласование" }
    }

    private fun checkProvider(offer: Long, provider: Long, archived: Boolean = false) =
        ensure(catalog.lockOffer(offer, archived) == provider) { "Предложение должно принадлежать провайдеру аренды" }

    fun proposeSettlement(actor: Long, id: Long, change: SettlementChange): SettlementView {
        val row = withdrawals.settlement(id, lock = true)
        requireParticipant(actor == row.providerId, "Изменения предлагает провайдер аренды")
        row.checkOpen()
        val terms = when (change.kind) {
            "shift_date" -> change.copy(terms = null, offer = null).also {
                require(it.start != null && it.end != null && it.start.isAfter(OffsetDateTime.now()) && it.start.isBefore(it.end)) {
                    "Укажите будущий период аренды с окончанием позже начала"
                }
            }
            "change_terms" -> {
                require(!change.terms.isNullOrBlank()) { "Укажите новые условия" }
                SettlementChange(change.kind, terms = change.terms.trim())
            }
            "replace_resources" -> {
                val offer = requireNotNull(change.offer) { "Укажите номер предложения для замены" }
                checkProvider(offer, row.providerId)
                val ids = catalog.equipmentIds(offer)
                ensure(ids.isNotEmpty() && ids.all { withdrawals.available(it, offer, row) }) { "Замена недоступна на период аренды" }
                SettlementChange(change.kind, offer = offer)
            }
            else -> throw IllegalArgumentException("Выберите способ урегулирования")
        }
        val proposal = Proposal(terms, withdrawals.snapshot(row.rentalId))
        withdrawals.save(id, change.kind, json.writeValueAsString(proposal))
        row.notify(row.tenantId, "Предложено урегулирование аренды")
        return row.copy(providerConfirmed = false, tenantConfirmed = false).view(proposal)
    }

    fun consentSettlement(actor: Long, id: Long, revision: String? = null): Boolean {
        val row = withdrawals.settlement(id, lock = true)
        requireParticipant(actor == row.providerId || actor == row.tenantId, "Согласие дают стороны аренды")
        val proposal = row.proposal() ?: throw BusinessConflict("Нет предложения для согласования")
        ensure(proposal.version == 1 && (revision == null || revision == proposal.revision(row.deadline))) { "Предложение изменилось" }
        if (proposal.applied) return true
        row.checkOpen()
        ensure(proposal.baseline == withdrawals.snapshot(row.rentalId)) { "Аренда изменилась. Требуется новое предложение" }
        val tenant = row.tenantConfirmed || actor == row.tenantId
        val provider = row.providerConfirmed || actor == row.providerId
        val applied = tenant && provider
        if (applied) {
            applyChange(row, proposal)
            row.notify(row.tenantId, "Урегулирование аренды применено")
            row.notify(row.providerId, "Урегулирование аренды применено")
        }
        withdrawals.save(id, proposal.change.kind, json.writeValueAsString(proposal.copy(applied = applied)), tenant, provider)
        return applied
    }
    
    private fun applyChange(row: SettlementRecord, proposal: Proposal) {
        val id = row.rentalId
        val change = proposal.change
        val offer = change.offer ?: row.offerId
        val start = change.start ?: row.startsAt
        val end = change.end ?: row.endsAt
        ensure(change.start == null || change.start.isAfter(OffsetDateTime.now())) { "Выберите другой период аренды" }
        checkProvider(offer, row.providerId, archived = change.offer == null)
        val previous = rentalData.equipmentIds(id)
        val resources = if (change.offer == null) previous else catalog.equipmentIds(offer)
        ensure(resources.isNotEmpty()) { "В предложении нет доступных узлов" }
        (previous + resources).distinct().sorted().forEach { withdrawals.lockEquipment(it) }
        val status = withdrawals.lockRental(id)
        ensure(status in setOf("active", "confirmed") && withdrawals.snapshot(id) == proposal.baseline &&
            withdrawals.hasConflicts(row.withdrawalId, id)) { "Аренда изменилась. Проверьте конфликты" }
        if (change.offer != null) withdrawals.replaceResources(id, resources)
        withdrawals.updateRental(id, offer, start, end, change.terms)
        ensure(change.kind == "change_terms" || !withdrawals.hasConflicts(row.withdrawalId, id)) { "Выбранный вариант не освобождает узел" }
        if (status == "active") withdrawals.restoreActiveStatus(id)
    }
}
