package ru.itmo.kursach.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject
import org.springframework.http.HttpStatus.*
import org.springframework.web.bind.annotation.*
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.service.*

@RestController @RequestMapping("/api/clusters")
@Tag(name = "UC-03. Создание кластера")
class ClusterController(private val clusters: ClusterService) {
    @PostMapping(consumes = [JSON]) @ResponseStatus(CREATED) @Operation(summary = "Предложить состав кластера")
    fun propose(@RequestParam actorId: Long, @RequestBody request: ClusterDraft) =
        get(actorId, clusters.propose(actorId, request.terms, request.nodes))
    @GetMapping @Operation(summary = "Посмотреть действующие и доступные участнику проекты кластеров")
    fun list(@RequestParam actorId: Long, @ParameterObject paging: Paging) = clusters.list(actorId, paging)
    @GetMapping("/{id}") @Operation(operationId = "get_4", summary = "Посмотреть состав кластера, доли и условия")
    fun get(@RequestParam actorId: Long, @PathVariable id: Long) = clusters.get(actorId, id)
    @PutMapping("/{id}/draft", consumes = [JSON]) @Operation(summary = "Пересмотреть состав и условия, сбросить согласия")
    fun revise(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody draft: ClusterDraft) =
        clusters.reviseCreation(actorId, id, draft.terms, draft.nodes)
    @PutMapping("/{id}/consent", consumes = [JSON]) @Operation(summary = "Согласиться на включение своих узлов")
    fun consent(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody request: ConsentRequest) =
        clusters.consentCreation(actorId, id, request.revision)
    @PutMapping("/{id}/activation") @Operation(summary = "Активировать согласованный кластер")
    fun activate(@RequestParam actorId: Long, @PathVariable id: Long) = clusters.activate(actorId, id)
    @PutMapping("/{id}/cancellation") @Operation(summary = "Отменить создание кластера")
    fun cancel(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody(required = false) request: ConsentRequest?) =
        clusters.cancelCreation(actorId, id, request?.revision)
}

@RestController @RequestMapping("/api")
@Tag(name = "UC-04. Присоединение к кластеру")
class ClusterJoinController(private val clusters: ClusterService) {
    @PostMapping("/clusters/{clusterId}/join-proposals", consumes = [JSON]) @ResponseStatus(CREATED)
    @Operation(summary = "Предложить новый узел и раскладку долей", description = "Ключи shares — ID активных включений из состава кластера.")
    fun propose(@RequestParam actorId: Long, @PathVariable clusterId: Long, @RequestBody request: JoinRequest) =
        get(actorId, clusters.proposeJoin(actorId, clusterId, request))
    @GetMapping("/clusters/{clusterId}/join-proposals") @Operation(summary = "Посмотреть доступные предложения о присоединении")
    fun list(@RequestParam actorId: Long, @PathVariable clusterId: Long) = clusters.listJoinProposals(actorId, clusterId)
    @GetMapping("/join-proposals/{id}") @Operation(summary = "Посмотреть заявку, доли и согласия владельцев")
    fun get(@RequestParam actorId: Long, @PathVariable id: Long) = clusters.getJoinProposal(actorId, id)
    @PutMapping("/join-proposals/{id}", consumes = [JSON]) @Operation(summary = "Пересмотреть условия, сбросить согласия")
    fun revise(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody request: JoinRevision) =
        clusters.reviseJoin(actorId, id, request)
    @PutMapping("/join-proposals/{id}/consent", consumes = [JSON]) @Operation(summary = "Согласовать присоединение от своего имени")
    fun consent(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody request: ConsentRequest) =
        ConsentResult(clusters.consentJoin(actorId, id, request.revision))
    @PutMapping("/join-proposals/{id}/rejection") @ResponseStatus(NO_CONTENT) @Operation(summary = "Отклонить присоединение")
    fun reject(@RequestParam actorId: Long, @PathVariable id: Long, @RequestBody request: ConsentRequest) =
        clusters.rejectJoin(actorId, id, request.revision)
}
