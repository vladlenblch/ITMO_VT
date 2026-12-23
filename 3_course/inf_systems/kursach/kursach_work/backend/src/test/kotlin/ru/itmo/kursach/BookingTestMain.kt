package ru.itmo.kursach

import org.junit.platform.engine.discovery.DiscoverySelectors.selectMethod
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder
import org.junit.platform.launcher.core.LauncherFactory
import org.junit.platform.launcher.listeners.SummaryGeneratingListener
import java.io.PrintWriter

fun main() {
    check(!System.getenv("KURSACH_UC1_JDBC").isNullOrBlank()) { "Set KURSACH_UC1_JDBC for the UC-01 demo" }
    val request = LauncherDiscoveryRequestBuilder.request()
        .selectors(selectMethod(RentalBookingIntegrationTest::class.java, "bookRental"))
        .build()
    val listener = SummaryGeneratingListener()
    LauncherFactory.create().execute(request, listener)
    val output = PrintWriter(System.out, true)
    listener.summary.printTo(output)
    listener.summary.printFailuresTo(output)
    output.flush()
    check(listener.summary.testsSucceededCount == 1L) { "UC-01 test did not pass" }
}
