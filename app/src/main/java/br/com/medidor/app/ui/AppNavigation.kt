package br.com.medidor.app.ui

internal object AppNavigation {
    fun open(history: List<String>, destination: Destination): List<String> = when {
        destination == Destination.HOME -> listOf(destination.name)
        // Leaving the editor never goes to the camera that brought its plan, which would look like the plan was lost.
        destination == Destination.ARCHITECT && destination.name !in history && history.lastOrNull() == Destination.ARCHITECT_SCAN.name ->
            open(history.dropLast(1), Destination.ARCHITECT_HOME) + destination.name
        // Going to a screen that is already open returns to it, so that going back never repeats a screen.
        destination.name in history -> history.take(history.indexOf(destination.name) + 1)
        else -> history + destination.name
    }

    fun back(history: List<String>): List<String> =
        history.dropLast(1).ifEmpty { listOf(Destination.HOME.name) }
}
