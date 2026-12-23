package ru.itmo.kursach

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext
import ru.itmo.kursach.dto.*
import ru.itmo.kursach.repository.scalar
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.OffsetDateTime

class HttpApiIntegrationTest {
    @Test
    fun `swagger and all four HTTP workflows work with PostgreSQL`() = withDatabase(web = true) { jdbc ->
        val client = ApiClient((this as ServletWebServerApplicationContext).webServer.port,
            getBean(ObjectMapper::class.java))

        val spec = client.json("GET", "/v3/api-docs")
        assertTrue(spec["paths"].has("/api/rentals"))
        assertTrue(spec["paths"].has("/api/withdrawals/{id}/confirmation"))
        assertTrue(spec["paths"].has("/api/clusters/{id}/activation"))
        assertTrue(spec["paths"].has("/api/join-proposals/{id}/consent"))
        assertFalse(spec["components"].has("securitySchemes"))
        assertFalse(spec["paths"].has("/api/accounts"))
        assertFalse(spec["paths"].has("/api/accounts/me"))
        assertTrue(spec["components"]["schemas"]["BookingRequest"]["required"].any { it.asText() == "tenantId" })
        assertTrue(client.request("GET", "/swagger-ui/index.html").body().contains("Swagger UI"))

        client.request("GET", "/api/rentals", expected = 400)
        val (owner, tenant, member, newcomer, stranger) = listOf("owner", "tenant", "member", "newcomer", "stranger").map {
            jdbc.scalar<Long>("INSERT INTO account(login, password_hash) VALUES (?, 'test') RETURNING id", it)
        }

        val firstEquipment = client.equipment(owner)
        val clusterEquipment = client.equipment(owner)
        val memberEquipment = client.equipment(member)
        val joiningEquipment = client.equipment(newcomer)
        val secondPage = client.json("GET", "/api/equipment?ownerId=$owner&page=1&size=1")
        assertEquals(firstEquipment, secondPage.single()["id"].asLong())
        val badPage = client.request("GET", "/api/equipment?page=bad", expected = 400)
        assertEquals("application/problem+json", badPage.headers().firstValue("Content-Type").get())
        val now = OffsetDateTime.now().withMinute(0).withSecond(0).withNano(0)
        val start = now.plusDays(3)
        val end = start.plusHours(1)
        val offerRequest = OfferRequest(equipmentId = firstEquipment,
            availability = listOf(AvailabilityPeriod(now.minusHours(1), now.plusDays(30))),
            tariffs = (1..7).map { TariffPeriod(it, "00:00", "24:00", BigDecimal("100.00")) })
        client.request("POST", "/api/offers?actorId=$stranger", offerRequest, 403)
        val offerId = client.json("POST", "/api/offers?actorId=$owner", offerRequest, 201)["offer"]["id"].asLong()
        val availabilityPath = "/api/offers/$offerId/availability?start=${start.toInstant()}&end=${end.toInstant()}"
        assertTrue(client.json("GET", availabilityPath)["available"].asBoolean())

        // A request submitted before a booking must not silently miss the new conflict.
        val withdrawal = client.json("POST", "/api/withdrawals?actorId=$owner",
            WithdrawalRequest(firstEquipment, "maintenance", start, end, now.plusDays(1)), 201)["id"].asLong()
        assertTrue(client.json("GET", "/api/withdrawals/$withdrawal/settlements?actorId=$owner").isEmpty)
        client.request("POST", "/api/rentals", mapOf("offerId" to offerId, "start" to start, "end" to end, "acceptedTerms" to true), 400)
        client.request("POST", "/api/rentals", BookingRequest(tenant, offerId, start, end, false), 400)
        val rental = client.json("POST", "/api/rentals", BookingRequest(tenant, offerId, start, end, true), 201)
        val rentalId = rental["id"].asLong()
        assertEquals("confirmed", rental["status"].asText())
        assertEquals(tenant, rental["tenantId"].asLong())
        assertEquals(owner, rental["providerId"].asLong())
        assertEquals(0, BigDecimal("100.00").compareTo(rental["cost"].decimalValue()))
        assertFalse(client.json("GET", availabilityPath)["available"].asBoolean())
        client.request("POST", "/api/rentals", BookingRequest(tenant, offerId, start, end, true), 409)
        client.request("GET", "/api/rentals/$rentalId?actorId=$stranger", expected = 403)
        assertEquals(1, client.json("GET", "/api/rentals/$rentalId?actorId=$tenant")["deposits"].size())
        assertEquals(2, client.json("GET", "/api/rentals/$rentalId?actorId=$tenant")["financialOperations"].size())
        assertEquals(1, client.json("GET", "/api/rentals/$rentalId?actorId=$owner")["financialOperations"].size())

        // The same participant can rent one machine and provide another.
        val ownOffer = client.json("POST", "/api/offers?actorId=$tenant",
            offerRequest.copy(equipmentId = client.equipment(tenant)), 201)["offer"]["id"].asLong()
        val providedId = client.json("POST", "/api/rentals", BookingRequest(owner, ownOffer, start, end, true), 201)["id"].asLong()
        val list = "/api/rentals?actorId=$tenant"
        assertEquals(listOf(providedId, rentalId), client.json("GET", list).map { it["id"].asLong() })
        assertEquals(rentalId, client.json("GET", "$list&role=tenant&size=1").single()["id"].asLong())
        assertEquals(providedId, client.json("GET", "$list&role=provider").single()["id"].asLong())
        client.request("GET", "$list&role=unknown", expected = 400)

        client.request("PUT", "/api/withdrawals/$withdrawal/confirmation?actorId=$owner", expected = 409)
        val settlements = client.json("PUT", "/api/withdrawals/$withdrawal/settlements?actorId=$owner",
            RefreshSettlements(now.plusDays(1)))
        assertEquals(1, settlements.size())
        val settlementId = settlements[0]["id"].asLong()
        client.request("GET", "/api/settlements/$settlementId?actorId=$stranger", expected = 403)
        val oldSettlement = client.json("PUT", "/api/settlements/$settlementId/proposal?actorId=$owner",
            SettlementChange("shift_date", start.plusDays(1), end.plusDays(1)))
        val finalSettlement = client.json("PUT", "/api/settlements/$settlementId/proposal?actorId=$owner",
            SettlementChange("shift_date", start.plusDays(2), end.plusDays(2)))
        client.request("PUT", "/api/settlements/$settlementId/consent?actorId=$tenant",
            ConsentRequest(oldSettlement["revision"].asText()), 409)
        val settlementConsent = ConsentRequest(finalSettlement["revision"].asText())
        assertFalse(client.json("PUT", "/api/settlements/$settlementId/consent?actorId=$owner", settlementConsent)["applied"].asBoolean())
        assertTrue(client.json("PUT", "/api/settlements/$settlementId/consent?actorId=$tenant", settlementConsent)["applied"].asBoolean())
        assertEquals("confirmed", client.json("PUT", "/api/withdrawals/$withdrawal/confirmation?actorId=$owner")["status"].asText())
        assertEquals(start.plusDays(2).toInstant(), jdbc.queryForObject(
            "SELECT starts_at FROM rental WHERE id=?",
            { rs, _ -> rs.getObject(1, OffsetDateTime::class.java) }, rentalId)!!.toInstant())
        val notifications = client.json("GET", "/api/notifications?actorId=$tenant")
        assertTrue(notifications.size() >= 3)
        client.request("PUT", "/api/notifications/${notifications[0]["id"].asLong()}/read?actorId=$tenant", expected = 204)

        val draft = ClusterDraft(
            ClusterTerms("Terms", "Distribution"),
            listOf(ClusterNode(clusterEquipment, start, end, BigDecimal(60)),
                ClusterNode(memberEquipment, start, end, BigDecimal(40))))
        val cluster = client.json("POST", "/api/clusters?actorId=$owner", draft, 201)
        val clusterId = cluster["cluster"]["id"].asLong()
        client.request("GET", "/api/clusters/$clusterId?actorId=$stranger", expected = 403)
        client.request("PUT", "/api/clusters/$clusterId/activation?actorId=$owner", expected = 409)
        val oldDraftConsent = ConsentRequest(cluster["revision"].asText())
        client.json("PUT", "/api/clusters/$clusterId/consent?actorId=$owner", oldDraftConsent)
        val revised = client.json("PUT", "/api/clusters/$clusterId/draft?actorId=$owner",
            draft.copy(terms = ClusterTerms("Revised terms", "Distribution")))
        client.request("PUT", "/api/clusters/$clusterId/consent?actorId=$member", oldDraftConsent, 409)
        val draftConsent = ConsentRequest(revised["revision"].asText())
        client.json("PUT", "/api/clusters/$clusterId/consent?actorId=$owner", draftConsent)
        client.json("PUT", "/api/clusters/$clusterId/consent?actorId=$member", draftConsent)
        val active = client.json("PUT", "/api/clusters/$clusterId/activation?actorId=$owner")
        assertEquals("active", active["cluster"]["status"].asText())
        assertEquals(2, active["members"].size())
        val shares = mapOf(active["members"][0]["id"].asLong() to BigDecimal(45),
            active["members"][1]["id"].asLong() to BigDecimal(35))
        val joinRequest = JoinRequest(ClusterNode(joiningEquipment, start, end, BigDecimal(20)),
            shares, ClusterTerms("New terms", "New distribution"))
        val proposal = client.json("POST", "/api/clusters/$clusterId/join-proposals?actorId=$newcomer", joinRequest, 201)
        val proposalId = proposal["id"].asLong()
        assertTrue(proposal["requiredOwners"].map { it.asLong() }.containsAll(listOf(owner, member, newcomer)))
        val revisedJoin = client.json("PUT", "/api/join-proposals/$proposalId?actorId=$newcomer",
            JoinRevision(start, end, BigDecimal(20), shares, ClusterTerms("Revised join", "New distribution")))
        val joinConsent = ConsentRequest(revisedJoin["revision"].asText())
        client.request("PUT", "/api/join-proposals/$proposalId/consent?actorId=$member",
            ConsentRequest(proposal["revision"].asText()), 409)
        client.request("PUT", "/api/join-proposals/$proposalId/consent?actorId=$stranger", joinConsent, 403)
        assertFalse(client.json("PUT", "/api/join-proposals/$proposalId/consent?actorId=$owner", joinConsent)["applied"].asBoolean())
        assertFalse(client.json("PUT", "/api/join-proposals/$proposalId/consent?actorId=$member", joinConsent)["applied"].asBoolean())
        assertTrue(client.json("PUT", "/api/join-proposals/$proposalId/consent?actorId=$newcomer", joinConsent)["applied"].asBoolean())
        assertEquals(3, client.json("GET", "/api/clusters/$clusterId?actorId=$stranger")["members"].size())
        assertEquals("active", client.json("GET", "/api/join-proposals/$proposalId?actorId=$member")["status"].asText())

        // The owner withdrawing a cluster node and the provider of the rental may be different accounts.
        val clusterOffer = client.json("POST", "/api/offers?actorId=$owner",
            offerRequest.copy(equipmentId = null, clusterId = clusterId, availability = listOf(AvailabilityPeriod(start, end))), 201)["offer"]["id"].asLong()
        client.json("POST", "/api/rentals", BookingRequest(tenant, clusterOffer, start, end, true), 201)
        val nodeWithdrawal = client.json("POST", "/api/withdrawals?actorId=$member",
            WithdrawalRequest(memberEquipment, "node maintenance", start, end, now.plusDays(1)), 201)["id"].asLong()
        val nodeSettlements = client.json("GET", "/api/withdrawals/$nodeWithdrawal/settlements?actorId=$member")
        assertEquals(1, nodeSettlements.size())
        val nodeSettlement = nodeSettlements[0]["id"].asLong()
        assertEquals(owner, client.json("GET", "/api/settlements/$nodeSettlement?actorId=$member")["providerId"].asLong())
        assertEquals(1, client.json("GET", "/api/withdrawals/$nodeWithdrawal/settlements?actorId=$owner").size())
        client.request("PUT", "/api/withdrawals/$nodeWithdrawal/confirmation?actorId=$member", expected = 409)
        client.request("PUT", "/api/settlements/$nodeSettlement/proposal?actorId=$member",
            SettlementChange("shift_date", start.plusDays(1), end.plusDays(1)), 403)
        assertTrue(client.json("GET", "/api/notifications?actorId=$owner").any { it["text"].asText().contains("Узел кластера") })
        client.json("PUT", "/api/withdrawals/$nodeWithdrawal/cancellation?actorId=$member")
    }

    private class ApiClient(port: Int, private val mapper: ObjectMapper) {
        private val base = "http://127.0.0.1:$port"
        private val client = HttpClient.newHttpClient()

        fun equipment(owner: Long): Long = json("POST", "/api/equipment?actorId=$owner",
            EquipmentRequest("Test CPU", 16, storageGb = 100, networkMbps = 100, softwareEnvironment = "Linux"), 201)["id"].asLong()

        fun json(method: String, path: String, body: Any? = null, expected: Int = 200): JsonNode =
            mapper.readTree(request(method, path, body, expected).body())

        fun request(method: String, path: String, body: Any? = null,
                    expected: Int = 200): HttpResponse<String> {
            val builder = HttpRequest.newBuilder(URI.create(base + path))
            if (body != null) builder.header("Content-Type", "application/json")
            val publisher = if (body == null) HttpRequest.BodyPublishers.noBody()
                            else HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))
            val response = client.send(builder.method(method, publisher).build(), HttpResponse.BodyHandlers.ofString())
            assertEquals(expected, response.statusCode(), "$method $path: ${response.body()}")
            return response
        }
    }
}
