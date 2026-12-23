package ru.itmo.kursach

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import ru.itmo.kursach.model.Rental
import ru.itmo.kursach.repository.DatabaseOperations
import ru.itmo.kursach.repository.RentalDataRepository
import ru.itmo.kursach.repository.RentalRepository
import ru.itmo.kursach.exception.InvalidStoredRental
import ru.itmo.kursach.service.RentalService
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.Optional

class RentalReadValidationTest {
    @Test
    fun `rejects an invalid status returned by the repository`() {
        val repository = Mockito.mock(RentalRepository::class.java)
        val operations = Mockito.mock(DatabaseOperations::class.java)
        val data = Mockito.mock(RentalDataRepository::class.java)
        val start = OffsetDateTime.parse("2026-12-07T10:00:00Z")
        Mockito.`when`(repository.findById(7L)).thenReturn(
            Optional.of(Rental(7, 1, 2, 3, start, start.plusHours(1), BigDecimal.TEN, "corrupt")),
        )
        assertThrows(InvalidStoredRental::class.java) {
            RentalService(repository, operations, data).get(2, 7)
        }
    }
}
