package br.com.medidor.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AppNavigationTest {
    private fun open(vararg screens: Destination) =
        screens.fold(listOf(Destination.HOME.name)) { history, screen -> AppNavigation.open(history, screen) }

    @Test fun backReturnsThroughWhatWasOpenedAndHomeClearsHistory() {
        val history = open(Destination.MORE, Destination.AREA)
        assertEquals(open(Destination.MORE), AppNavigation.back(history))
        assertEquals(history, AppNavigation.open(history, Destination.AREA))
        assertEquals(open(), AppNavigation.open(history, Destination.HOME))
        assertEquals(open(), AppNavigation.back(emptyList()))
    }

    @Test fun leavingTheEditorGoesToTheSavedPlansAndThenOutOfTheArchitect() {
        val editor = open(Destination.ARCHITECT_HOME, Destination.ARCHITECT)
        // Whether the first plan came straight from the home of the app or a new one from the saved plans.
        assertEquals(editor, open(Destination.ARCHITECT_SCAN, Destination.ARCHITECT))
        assertEquals(editor, open(Destination.ARCHITECT_HOME, Destination.ARCHITECT_SCAN, Destination.ARCHITECT))
        assertEquals(open(Destination.ARCHITECT_HOME), AppNavigation.back(editor))
        assertEquals(open(), AppNavigation.back(AppNavigation.back(editor)))
        assertEquals(open(Destination.MORE, Destination.ARCHITECT_HOME),
            AppNavigation.back(open(Destination.MORE, Destination.ARCHITECT_SCAN, Destination.ARCHITECT)))
    }

    @Test fun givingUpOnScanningFromTheEditorReturnsToTheEditor() {
        val editor = open(Destination.ARCHITECT_HOME, Destination.ARCHITECT)
        val scan = AppNavigation.open(editor, Destination.ARCHITECT_SCAN)
        assertEquals(editor, AppNavigation.back(scan))
        assertEquals(editor, AppNavigation.open(scan, Destination.ARCHITECT))
    }

    @Test fun theEditorOpenedByTheScannerGoesBackToTheScanner() =
        assertEquals(open(Destination.SCANNER), AppNavigation.back(open(Destination.SCANNER, Destination.ARCHITECT)))
}
