package ru.itmo.kursach

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.OffsetDateTime
import java.util.UUID

internal fun withDatabase(web: Boolean = false, test: ConfigurableApplicationContext.(JdbcTemplate) -> Unit) {
    val url = System.getenv("KURSACH_TEST_JDBC")
    assumeTrue(url != null, "KURSACH_TEST_JDBC must point to a dedicated test database")
    val user = System.getenv("KURSACH_TEST_USER") ?: "postgres"
    val password = System.getenv("KURSACH_TEST_PASSWORD") ?: ""
    val schema = "stage3_" + UUID.randomUUID().toString().replace("-", "")
    val scopedUrl = url + (if ('?' in url) "&" else "?") + "currentSchema=$schema"
    DriverManager.getConnection(url, user, password).use { connection ->
        connection.createStatement().use { statement ->
            statement.execute("CREATE SCHEMA $schema")
            try {
                statement.execute("SET search_path TO $schema")
                listOf("01_create_tables", "02_triggers", "03_functions", "04_indexes").forEach {
                    statement.execute(Files.readString(Path.of("../sql/$it.sql")))
                }
                val app = SpringApplicationBuilder(Application::class.java)
                if (!web) app.web(WebApplicationType.NONE)
                app.run("--spring.datasource.url=$scopedUrl", "--spring.datasource.username=$user",
                    "--spring.datasource.password=$password", "--server.port=0").use { context ->
                    context.test(context.getBean(JdbcTemplate::class.java))
                }
            } finally {
                statement.execute("SET search_path TO pg_catalog")
                statement.execute("DROP SCHEMA $schema CASCADE")
            }
        }
    }
}

internal fun withBookingOffer(test: ConfigurableApplicationContext.(JdbcTemplate, Long, OffsetDateTime) -> Long) {
    val url = System.getenv("KURSACH_UC1_JDBC")
    if (url.isNullOrBlank()) return withDatabase { jdbc ->
        test(jdbc, jdbc.prepareRentalOffer(), OffsetDateTime.now().plusDays(1))
    }

    // On Helios the role can use its seeded tables, but cannot create a separate schema.
    SpringApplicationBuilder(Application::class.java).web(WebApplicationType.NONE).run("--spring.datasource.url=$url").use { app ->
        val jdbc = app.getBean(JdbcTemplate::class.java)
        val counts = """SELECT (SELECT count(*) FROM rental) AS rental,
            (SELECT count(*) FROM rental_resource) AS rental_resource,
            (SELECT count(*) FROM deposit) AS deposit,
            (SELECT count(*) FROM financial_operation) AS financial_operation"""
        TransactionTemplate(app.getBean(PlatformTransactionManager::class.java)).executeWithoutResult { tx ->
            tx.setRollbackOnly()
            println("До оформления    " + jdbc.queryForMap(counts))
            // Offer 1 in 05_seed.sql belongs to Alice. Bob rents one hour at the daytime rate.
            val start = jdbc.queryForObject("""SELECT slot FROM generate_series(
                date_trunc('day',now(),'UTC') + interval '33 hours', now() + interval '1 year', interval '24 hours') slot
                WHERE is_equipment_available(1,slot,slot+interval '1 hour',NULL,1)
                  AND rental_cost(1,slot,slot+interval '1 hour')=100 LIMIT 1""", OffsetDateTime::class.java)
            val id = app.test(jdbc, 1L, checkNotNull(start))
            println("После оформления " + jdbc.queryForMap(counts))
            println(jdbc.queryForMap("""SELECT r.id, r.tenant_id, r.provider_id, rr.equipment_id,
                r.ends_at - r.starts_at AS duration, r.agreed_cost, r.status
                FROM rental r JOIN rental_resource rr ON rr.rental_id=r.id WHERE r.id=?""", id))
            jdbc.queryForList("SELECT party, amount, status FROM deposit WHERE rental_id=? ORDER BY id", id).forEach(::println)
            jdbc.queryForList("SELECT operation_type, account_id, amount, status FROM financial_operation WHERE rental_id=? ORDER BY id", id)
                .forEach(::println)
        }
        println("После отката     " + jdbc.queryForMap(counts))
    }
}

internal fun JdbcTemplate.prepareRentalOffer(): Long {
    update("INSERT INTO account(login,password_hash) VALUES ('owner','test'),('tenant','test')")
    addEquipment(1)
    return addOffer(1, days = 10)
}

internal fun JdbcTemplate.addEquipment(vararg owners: Long) {
    owners.forEach {
        update("""INSERT INTO equipment(owner_id,cpu,ram_gb,storage_gb,network_mbps,software_environment)
            VALUES (?,'test',8,100,100,'test')""", it)
    }
}

internal fun JdbcTemplate.addOffer(equipment: Long, days: Int): Long {
    val offer = queryForObject("""INSERT INTO offer(equipment_id,timezone,publication_status,published_at)
        VALUES (?,'UTC','published',now()) RETURNING id""", Long::class.java, equipment)!!
    update("INSERT INTO availability_period(offer_id,starts_at,ends_at) VALUES (?,now(),now()+make_interval(days => ?))",
        offer, days)
    update("""INSERT INTO tariff(offer_id,day_of_week,time_from,time_to,price_per_hour)
        SELECT ?,d,'00:00','24:00',100 FROM generate_series(1,7) d""", offer)
    return offer
}
