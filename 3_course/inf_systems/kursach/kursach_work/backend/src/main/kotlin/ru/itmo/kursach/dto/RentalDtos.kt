package ru.itmo.kursach.dto

import io.swagger.v3.oas.annotations.media.Schema
import java.math.BigDecimal
import java.time.OffsetDateTime

data class BookingRequest(
    @field:Schema(example = "2") val tenantId: Long,
    @field:Schema(example = "1") val offerId: Long,
    @field:Schema(example = "2027-01-16T09:00:00Z") val start: OffsetDateTime,
    @field:Schema(example = "2027-01-16T10:00:00Z") val end: OffsetDateTime,
    @field:Schema(example = "true") val acceptedTerms: Boolean,
    val expectedCost: BigDecimal? = null, val expectedDeposit: BigDecimal? = null, val equipmentIds: List<Long>? = null
)

data class RentalView(val id: Long, val status: String, val cost: BigDecimal, val offerId: Long, val tenantId: Long,
                      val providerId: Long, val startsAt: OffsetDateTime, val endsAt: OffsetDateTime, val acceptedTerms: String)
data class FinancialOperation(val id: Long, val type: String, val amount: BigDecimal, val status: String)
data class DepositView(val id: Long, val party: String, val amount: BigDecimal, val status: String)
data class RentalDetails(val rental: RentalView, val equipmentIds: List<Long>, val deposits: List<DepositView>,
                         val financialOperations: List<FinancialOperation>, val insurance: String? = null,
                         val estimatedDeposit: BigDecimal? = null)

data class WithdrawalRequest(val equipmentId: Long, val reason: String, val from: OffsetDateTime,
                             val to: OffsetDateTime? = null, val deadline: OffsetDateTime)
data class RescheduleWithdrawal(val from: OffsetDateTime, val to: OffsetDateTime? = null, val deadline: OffsetDateTime)
data class WithdrawalView(val id: Long, val equipmentId: Long, val providerId: Long, val reason: String,
                          val from: OffsetDateTime, val to: OffsetDateTime?, val status: String)
data class RefreshSettlements(val deadline: OffsetDateTime)
data class SettlementChange(
    @field:Schema(allowableValues = ["shift_date", "change_terms", "replace_resources"]) val kind: String,
    val start: OffsetDateTime? = null, val end: OffsetDateTime? = null, val terms: String? = null, val offer: Long? = null
)
data class SettlementView(val id: Long, val withdrawalId: Long, val rentalId: Long, val providerId: Long, val tenantId: Long,
                          val deadline: OffsetDateTime, val change: SettlementChange?, val tenantConfirmed: Boolean,
                          val providerConfirmed: Boolean, val applied: Boolean, val revision: String?, val conflicting: Boolean)
