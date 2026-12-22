package br.com.medidor.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppNavigationTest {
    private fun open(vararg screens: Destination) =
        screens.fold(listOf(Destination.HOME.name)) { history, screen -> AppNavigation.open(history, screen) }

    @Test fun backReturnsThroughWhatWasOpenedAndHomeClearsHistory() {
        val history = open(Destination.ARCHITECT_SCAN, Destination.ARCHITECT)
        assertEquals(open(Destination.ARCHITECT_SCAN), AppNavigation.back(history))
        assertEquals(history, AppNavigation.open(history, Destination.ARCHITECT))
        assertEquals(open(), AppNavigation.open(history, Destination.HOME))
        assertEquals(open(), AppNavigation.back(emptyList()))
    }

    @Test fun scanningAgainFromTheEditorDoesNotPileUpScreens() {
        val scan = open(Destination.ARCHITECT_SCAN, Destination.ARCHITECT, Destination.ARCHITECT_SCAN)
        assertEquals(open(Destination.ARCHITECT_SCAN), scan)
        assertEquals(open(Destination.ARCHITECT_SCAN, Destination.ARCHITECT), AppNavigation.open(scan, Destination.ARCHITECT))
    }
}
