package br.com.medidor.app.domain

internal fun counted(size: Int, one: String, many: String) = "$size ${if (size == 1) one else many}"

/** The short way from a photo of a plan to its model. Every step is a tool of the editor, opened in order. */
internal enum class PlanGuide(val tool: PlanTool, val title: String) {
    SCALE(PlanTool.SCALE, "Passo 1 de 3 · Escala"),
    WALLS(PlanTool.RECOGNIZE, "Passo 2 de 3 · Paredes"),
    MODEL(PlanTool.MODEL, "Passo 3 de 3 · Maquete 3D");

    companion object {
        /** Null when there is no photo to start from. The scale is already done when it was printed on the sheet. */
        fun next(floor: PlanFloor): PlanGuide? = when {
            floor.imageFile == null -> null
            !floor.calibrated -> SCALE
            floor.walls.isEmpty() -> WALLS
            else -> MODEL
        }

        /** What was found, and where to correct it. */
        fun summary(floor: PlanFloor): String {
            val doors = floor.openings.count { it.type == OpeningType.DOOR }
            val windows = floor.openings.size - doors
            val parts = listOfNotNull(counted(floor.walls.size, "parede", "paredes"),
                counted(doors, "porta", "portas").takeIf { doors > 0 },
                counted(windows, "janela", "janelas").takeIf { windows > 0 })
            val found = if (parts.size < 2) parts.joinToString() else parts.dropLast(1).joinToString(", ") + " e " + parts.last()
            return "Maquete pronta: $found. Se algo ficou errado, corrija em Ajustar ou Portas."
        }
    }
}
