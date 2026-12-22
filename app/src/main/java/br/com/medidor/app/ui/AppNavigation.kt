package br.com.medidor.app.ui

internal object AppNavigation {
    fun open(history: List<String>, destination: Destination): List<String> = when {
        destination == Destination.HOME -> listOf(destination.name)
        // Going to a screen that is already open returns to it, so that going back never repeats a screen.
        destination.name in history -> history.take(history.indexOf(destination.name) + 1)
        else -> history + destination.name
    }

    fun back(history: List<String>): List<String> =
        history.dropLast(1).ifEmpty { listOf(Destination.HOME.name) }
}
