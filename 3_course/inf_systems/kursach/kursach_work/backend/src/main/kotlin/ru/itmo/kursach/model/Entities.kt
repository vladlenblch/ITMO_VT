package ru.itmo.kursach.model

import jakarta.persistence.*
import java.math.BigDecimal
import java.time.OffsetDateTime

@MappedSuperclass abstract class GeneratedEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) var id: Long? = null
}

@Entity class Equipment(
    var ownerId: Long, var cpu: String, var ramGb: Int, var gpu: String?, var videoMemoryGb: Int?,
    var storageGb: Int, var networkMbps: Int, var softwareEnvironment: String, var status: String = "available"
) : GeneratedEntity()

@Entity class Offer(var equipmentId: Long?, var clusterId: Long?, var timezone: String,
                    var publicationStatus: String = "draft", var publishedAt: OffsetDateTime? = null) : GeneratedEntity()

@Entity class Rental(
    @Id var id: Long, var offerId: Long, var tenantId: Long, var providerId: Long,
    var startsAt: OffsetDateTime, var endsAt: OffsetDateTime, var agreedCost: BigDecimal,
    var status: String, var acceptedTerms: String = "",
    var accessGrantedAt: OffsetDateTime? = null, var accessRevokedAt: OffsetDateTime? = null
)
