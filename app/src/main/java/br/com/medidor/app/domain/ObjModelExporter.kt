package br.com.medidor.app.domain

import java.io.Writer
import java.util.Locale

/**
 * Exports the model of the project to Wavefront OBJ, in meters and with y up, as most programs expect.
 * This is geometry only: no textures, engineering certification or AR data. Each material is a group, so that the
 * glass or the floors can be selected and painted at once.
 */
object ObjModelExporter {
    private const val MAX_FACES = 50_000

    fun write(plan: ArchitectPlan, writer: Writer): Int {
        val surfaces = PlanModel.of(plan, allFloors = true).surfaces()
        require(surfaces.isNotEmpty()) { "Desenhe paredes em pelo menos uma planta calibrada." }
        require(surfaces.size <= MAX_FACES) { "Modelo grande demais para exportação nesta versão." }
        writer.write("# Medidor - modelo arquitetonico estimado\n")
        writer.write("# Unidades: metros (OBJ nao define unidade formal). Eixo Y para cima.\n")
        writer.write("o Maquete_Arquitetonica\n")
        var index = 1
        for ((material, faces) in surfaces.groupBy { it.material }.toSortedMap()) {
            writer.write("g ${material.group}\n")
            for (face in faces) {
                for (p in face.corners) {
                    require(p.x.isFinite() && p.y.isFinite() && p.z.isFinite())
                    writer.write(String.format(Locale.US, "v %.6f %.6f %.6f\n", p.x, p.z, -p.y))
                }
                writer.write("f " + face.corners.indices.joinToString(" ") { (index + it).toString() } + "\n")
                index += face.corners.size
            }
        }
        writer.flush()
        return surfaces.size
    }

    private val ModelMaterial.group: String get() = when (this) {
        ModelMaterial.FLOOR -> "Pisos"
        ModelMaterial.WALL -> "Paredes"
        ModelMaterial.CUT -> "Topo_das_paredes"
        ModelMaterial.GLASS -> "Vidros"
    }
}
