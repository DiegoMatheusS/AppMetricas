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
    RECOGNIZE("Analisar planta"),
    PERSPECTIVE("Corrigir perspectiva"),
    FLOORS("Andares"),
    FIRST_LANDMARK("Ponto de alinhamento 1"),
    SECOND_LANDMARK("Ponto de alinhamento 2"),
    PROJECT("Projeto");

    /** [reason] tells why another tool was opened instead of the requested one. */
    data class Choice(val tool: PlanTool, val reason: String? = null)

    companion object {
        /** Ready to work on: the analysis of a new plan, then adjusting what it found. */
        fun starting(floor: PlanFloor): PlanTool = when {
            floor.imageFile == null -> PLAN
            floor.walls.isEmpty() -> RECOGNIZE
            else -> ADJUST
        }

        /** Opens the step that is missing instead of offering a tool that could not do anything yet. */
        fun open(target: PlanTool, floor: PlanFloor): Choice = when {
            target in listOf(PLAN, FLOORS, PROJECT) -> Choice(target)
            target == MODEL && floor.walls.isNotEmpty() -> Choice(target)
            floor.imageFile == null -> Choice(PLAN, "Escaneie ou importe a planta deste andar para começar.")
            target in listOf(RECOGNIZE, SCALE, PERSPECTIVE, FIRST_LANDMARK, SECOND_LANDMARK) -> Choice(target)
            target != DRAW && floor.walls.isEmpty() ->
                Choice(RECOGNIZE, "Toque em Analisar planta e o app encontra as paredes, portas e janelas.")
            !floor.calibrated -> Choice(SCALE,
                "Para desenhar à mão, marque a escala: toque nas duas pontas de uma medida que você conhece.")
            else -> Choice(target)
        }
    }
}
