package ru.itmo.kursach.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject
import org.springframework.http.HttpStatus.*
import org.springframework.web.bind.annotation.*
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.service.*

@RestController @RequestMapping("/api/rentals")
@Tag(name = "UC-01. Оформление аренды")
class RentalController(private val rentals: RentalService) {
    @PostMapping(consumes = [JSON]) @ResponseStatus(CREATED) @Operation(summary = "Оформить аренду с учётом оплаты и залогов")
    fun book(@RequestBody request: BookingRequest) = with(request) { rentals.book(tenantId, offerId, start, end, acceptedTerms, request) }

    @GetMapping @Operation(summary = "Посмотреть свои аренды")
    fun list(@RequestParam actorId: Long, @ParameterObject paging: Paging, @RequestParam role: String? = null) =
        rentals.list(actorId, paging, role)

    @GetMapping("/{id}") @Operation(operationId = "get_3", summary = "Посмотреть аренду, ресурсы, залог и операции своего счёта")
    fun get(@RequestParam actorId: Long, @PathVariable id: Long) = rentals.details(actorId, id)

    @PutMapping("/{id}/confirmation") @Operation(summary = "Подтвердить ожидающую аренду со стороны провайдера")
    fun confirm(@RequestParam actorId: Long, @PathVariable id: Long, @RequestParam(defaultValue = "false") acceptInsurance: Boolean) =
        rentals.confirm(actorId, id, acceptInsurance)

    @GetMapping("/{id}/financial-operations") @Operation(summary = "Посмотреть финансовые операции своего счёта по аренде")
    fun financial(@RequestParam actorId: Long, @PathVariable id: Long) = rentals.financialOperations(actorId, id)
}

@RestController @RequestMapping("/api")
@Tag(name = "UC-02. Вывод оборудования")
class WithdrawalController(private val withdrawals: WithdrawalService) {
    @PostMapping("/withdrawals", consumes = [JSON]) @ResponseStatus(CREATED) @Operation(summary = "Подать заявку на вывод оборудования")
    fun submit(@RequestParam actorId: Long, @RequestBody request: WithdrawalRequest) =
        CreatedId(withdrawals.submit(actorId, request))

    @GetMapping("/withdrawals") @Operation(summary = "Получить свои заявки и заявки, затрагивающие свои аренды")
    fun list(@RequestParam actorId: Long, @ParameterObject paging: Paging) = withdrawals.list(actorId, paging)

    @GetMapping("/withdrawals/{id}") @Operation(summary = "Посмотреть заявку")
    fun get(@RequestParam actorId: Long, @PathVariable id: Long) = withdrawals.get(actorId, id)

    @GetMapping("/withdrawals/{id}/settlements") @Operation(summary = "Посмотреть урегулирования затронутых аренд")
    fun settlements(@RequestParam actorId: Long, @PathVariable id: Long) = withdrawals.settlements(actorId, id)

    @PutMapping("/withdrawals/{id}/period", consumes = [JSON]) @Operation(summary = "Перенести период до начала согласования")
    fun reschedule(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody request: RescheduleWithdrawal) =
        withdrawals.reschedule(actorId, id, request.from, request.to, request.deadline)

    @PutMapping("/withdrawals/{id}/settlements", consumes = [JSON]) @Operation(summary = "Добавить урегулирования для новых конфликтующих аренд")
    fun refresh(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody request: RefreshSettlements) =
        withdrawals.refreshSettlements(actorId, id, request.deadline)

    @PutMapping("/withdrawals/{id}/confirmation") @Operation(summary = "Подтвердить вывод после урегулирования конфликтов")
    fun confirm(@RequestParam actorId: Long, @PathVariable id: Long) = get(actorId, withdrawals.confirm(actorId, id))

    @PutMapping("/withdrawals/{id}/cancellation") @Operation(summary = "Отменить неподтверждённую заявку")
    fun cancel(@RequestParam actorId: Long, @PathVariable id: Long) = withdrawals.cancel(actorId, id)

    @GetMapping("/settlements/{id}") @Operation(operationId = "get_2", summary = "Посмотреть предложенное урегулирование")
    fun settlement(@RequestParam actorId: Long, @PathVariable id: Long) = withdrawals.settlement(actorId, id)

    @PutMapping("/settlements/{id}/proposal", consumes = [JSON]) @Operation(summary = "Предложить перенос дат, изменение условий или замену ресурсов")
    fun propose(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody change: SettlementChange) =
        withdrawals.proposeSettlement(actorId, id, change)
        
    @PutMapping("/settlements/{id}/consent", consumes = [JSON]) @Operation(summary = "Подтвердить предложенное изменение от своего имени")
    fun consent(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody request: ConsentRequest) =
        ConsentResult(withdrawals.consentSettlement(actorId, id, request.revision))
}
