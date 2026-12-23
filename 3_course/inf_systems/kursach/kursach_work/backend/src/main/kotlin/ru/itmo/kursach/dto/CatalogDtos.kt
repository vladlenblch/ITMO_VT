package ru.itmo.kursach.dto

import io.swagger.v3.oas.annotations.media.Schema
import java.math.BigDecimal
import java.time.OffsetDateTime
import org.springframework.data.domain.*

data class Paging(@field:Schema(defaultValue = "0") val page: Int = 0, @field:Schema(defaultValue = "20") val size: Int = 20,
                  val previewNext: Boolean = false) {
    init { require(page >= 0 && size in 1..100) { "Укажите страницу от 0 и размер от 1 до 100" } }
    val limit get() = if (previewNext) size + 1 else size
    // Дополнительная строка показывает, есть ли следующая страница. Шаг остаётся прежним.
    fun request(): Pageable = object : Pageable by PageRequest.of(page, size, Sort.by("id").descending()) {
        override fun getPageSize() = limit
    }
}
data class ConsentResult(val applied: Boolean)
data class ConsentRequest(val revision: String)
data class CreatedId(val id: Long)

data class NotificationView(val id: Long, val kind: String, val objectType: String, val objectId: Long,
                            val text: String, val createdAt: OffsetDateTime, val readAt: OffsetDateTime?)

data class EquipmentRequest(val cpu: String, val ramGb: Int, val gpu: String? = null, val videoMemoryGb: Int? = null,
                            val storageGb: Int, val networkMbps: Int, val softwareEnvironment: String)
data class EquipmentView(val id: Long, val ownerId: Long, val cpu: String, val ramGb: Int, val gpu: String?,
                         val videoMemoryGb: Int?, val storageGb: Int, val networkMbps: Int,
                         val softwareEnvironment: String, val status: String)
data class AvailabilityPeriod(val start: OffsetDateTime, val end: OffsetDateTime)
data class AvailabilityView(val offerId: Long, val available: Boolean, val reason: String? = null,
                            val cost: BigDecimal? = null, val deposit: BigDecimal? = null, val equipmentIds: List<Long> = emptyList())
data class CatalogItem(val id: Long, val equipmentId: Long?, val clusterId: Long?, val cpu: String?,
                       val gpu: String?, val ramGb: Int?, val videoMemoryGb: Int?, val storageGb: Int?,
                       val softwareEnvironment: String?, val price: BigDecimal?)
data class TariffPeriod(val dayOfWeek: Int, val timeFrom: String, val timeTo: String, val pricePerHour: BigDecimal)
data class OfferRequest(val equipmentId: Long? = null, val clusterId: Long? = null, val timezone: String = "UTC",
                        val availability: List<AvailabilityPeriod>, val tariffs: List<TariffPeriod>)
data class OfferView(val id: Long, val equipmentId: Long?, val clusterId: Long?, val timezone: String, val publicationStatus: String)
data class OfferDetails(val offer: OfferView, val providerId: Long, val nodes: List<EquipmentView>, val equipmentIds: List<Long>,
                        val availability: List<AvailabilityPeriod>, val tariffs: List<TariffPeriod>)
