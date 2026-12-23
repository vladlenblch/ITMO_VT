package ru.itmo.kursach.dto

import java.math.BigDecimal
import java.time.OffsetDateTime

data class ClusterNode(val equipment: Long, val start: OffsetDateTime, val end: OffsetDateTime, val share: BigDecimal)
data class ClusterTerms(val responsibility: String, val income: String)
data class ClusterDraft(val terms: ClusterTerms, val nodes: List<ClusterNode>)
data class ClusterMember(val id: Long, val equipment: Long, val owner: Long, val share: BigDecimal,
                         val start: OffsetDateTime, val end: OffsetDateTime, val status: String, val consents: List<Long>)
data class ClusterView(val id: Long, val initiatorId: Long, val status: String, val terms: ClusterTerms)
data class ClusterDetails(val cluster: ClusterView, val members: List<ClusterMember>, val revision: String?,
                          val joinPending: Boolean, val publishedPeriod: AvailabilityPeriod?, val joins: List<JoinProposal>)

data class JoinRequest(val node: ClusterNode, val shares: Map<Long, BigDecimal>, val terms: ClusterTerms)
data class JoinRevision(val start: OffsetDateTime, val end: OffsetDateTime, val share: BigDecimal,
                        val shares: Map<Long, BigDecimal>, val terms: ClusterTerms, val revision: String? = null)
data class JoinProposal(val id: Long, val clusterId: Long, val node: ClusterNode, val shares: Map<Long, BigDecimal>,
                        val terms: ClusterTerms, val status: String, val requiredOwners: List<Long>,
                        val consents: List<Long>, val revision: String, val ownerId: Long)
