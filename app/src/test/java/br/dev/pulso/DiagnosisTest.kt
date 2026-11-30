package br.dev.pulso

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosisTest {
    @Test fun missingReadingsAreUnavailable() {
        assertEquals(List(4) { Status.UNAVAILABLE }, diagnose(null, null, null, null).map { it.status })
    }

    @Test fun thresholdBoundariesAreApplied() {
        val result = diagnose(true, Capacity(100, 10), 15.0, 45.0)
        assertEquals(listOf(Status.ATTENTION, Status.NORMAL, Status.ATTENTION, Status.ATTENTION),
            result.map { it.status })
    }

    @Test fun lowStorageCanBeTheOnlyAlert() {
        val result = diagnose(false, Capacity(100, 9), 16.0, 44.9)
        assertEquals(listOf("storage"), result.filter { it.status == Status.ATTENTION }.map { it.id })
    }
}
