package ru.itmo.kursach.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import java.time.OffsetDateTime
import org.springdoc.core.annotations.ParameterObject
import org.springframework.http.HttpStatus.*
import org.springframework.web.bind.annotation.*
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.service.*

internal const val JSON = "application/json"

@RestController @RequestMapping("/api/notifications")
@Tag(name = "Уведомления")
class NotificationController(private val notifications: NotificationService) {
    @GetMapping @Operation(summary = "Получить свои уведомления")
    fun list(@RequestParam actorId: Long, @ParameterObject paging: Paging) = notifications.list(actorId, paging)
    @PutMapping("/{id}/read") @ResponseStatus(NO_CONTENT) @Operation(summary = "Отметить уведомление прочитанным")
    fun read(@RequestParam actorId: Long, @PathVariable id: Long) = notifications.markRead(actorId, id)
}

@RestController @RequestMapping("/api")
@Tag(name = "Оборудование и предложения")
class CatalogController(private val catalog: CatalogService) {
    @GetMapping("/participants/{id}") @ResponseStatus(NO_CONTENT)
    fun participant(@PathVariable id: Long) = catalog.checkAccount(id)

    @PutMapping("/offers/{id}") @Operation(summary = "Заменить публикацию, сохранив старые договоры")
    fun revise(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody request: OfferRequest) =
        catalog.revise(actorId, id, request)
    @PutMapping("/offers/{id}/withdrawal") @ResponseStatus(NO_CONTENT)
    fun withdraw(@RequestParam actorId: Long, @PathVariable id: Long) = catalog.withdraw(actorId, id)

    @GetMapping("/catalog") @Operation(summary = "Поиск предложений с характеристиками и минимальной ставкой")
    fun search(@RequestParam(defaultValue = "") q: String, @RequestParam(defaultValue = "all") kind: String,
               @ParameterObject paging: Paging) = catalog.search(q, kind, paging)

    @PostMapping("/equipment", consumes = [JSON]) @ResponseStatus(CREATED) @Operation(summary = "Зарегистрировать оборудование")
    fun register(@RequestParam actorId: Long, @RequestBody request: EquipmentRequest) = catalog.registerEquipment(actorId, request)
    @GetMapping("/equipment") @Operation(summary = "Найти оборудование, в том числе по ID владельца")
    fun equipment(@RequestParam ownerId: Long?, @ParameterObject paging: Paging) = catalog.equipment(ownerId, paging)
    @PostMapping("/offers", consumes = [JSON]) @ResponseStatus(CREATED)
    @Operation(summary = "Опубликовать предложение с графиком доступности и тарифами")
    fun publish(@RequestParam actorId: Long, @RequestBody request: OfferRequest) = catalog.publishOffer(actorId, request)
    @GetMapping("/offers") @Operation(summary = "Получить опубликованные предложения")
    fun offers(@ParameterObject paging: Paging) = catalog.offers(paging)
    @GetMapping("/offers/{id}") @Operation(summary = "Посмотреть оборудование, периоды доступности и тарифы")
    fun offer(@PathVariable id: Long) = catalog.offer(id)
    @GetMapping("/offers/{id}/availability") @Operation(summary = "Проверить свободные ресурсы на запрошенный период")
    fun availability(@PathVariable id: Long, @RequestParam start: OffsetDateTime, @RequestParam end: OffsetDateTime,
                     @RequestParam actorId: Long?) = catalog.availability(id, start, end, actorId)
}
