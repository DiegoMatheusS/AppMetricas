package br.com.medidor.app.domain

/** What the plan editor is doing: how a tap on the plan is read and which controls are shown. */
enum class PlanTool(val title: String) {
    DRAW("Desenhar paredes"),
    ADJUST("Ajustar paredes"),
    OPENINGS("Portas e janelas"),
    ROOMS("Áreas dos cômodos"),
    SCALE("Escala da planta"),
    MODEL("Maquete 3D"),
    PLAN("Imagem da planta"),
    RECOGNIZE("Reconhecer paredes"),
    PERSPECTIVE("Corrigir perspectiva"),
    FLOORS("Andares"),
    FIRST_LANDMARK("Ponto de alinhamento 1"),
    SECOND_LANDMARK("Ponto de alinhamento 2"),
    PROJECT("Projeto");

    /** [reason] tells why another tool was opened instead of the requested one. */
    data class Choice(val tool: PlanTool, val reason: String? = null)

    companion object {
        /** Ready to work on: the scale while it is missing, then drawing, then adjusting what exists. */
        fun starting(floor: PlanFloor): PlanTool = when {
            floor.imageFile == null -> PLAN
            !floor.calibrated -> SCALE
            floor.walls.isEmpty() -> DRAW
            else -> ADJUST
        }

        /** Opens the step that is missing instead of offering a tool that could not do anything yet. */
        fun open(target: PlanTool, floor: PlanFloor): Choice = when {
            target in listOf(PLAN, FLOORS, PROJECT) -> Choice(target)
            target == MODEL && floor.walls.isNotEmpty() -> Choice(target)
            floor.imageFile == null -> Choice(PLAN, "Escaneie ou importe a planta deste andar para começar.")
            target in listOf(SCALE, PERSPECTIVE, FIRST_LANDMARK, SECOND_LANDMARK) -> Choice(target)
            !floor.calibrated -> Choice(SCALE, "Marque a escala primeiro: toque nas duas pontas de uma medida que você conhece.")
            target in listOf(ADJUST, OPENINGS, ROOMS, MODEL) && floor.walls.isEmpty() ->
                Choice(DRAW, "Desenhe a primeira parede: toque onde ela começa.")
            else -> Choice(target)
        }
    }
}
