package br.com.medidor.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.AtomicFile
import br.com.medidor.app.domain.ArchitectPlan
import java.io.File

/**
 * Versioned documents in transactional SQLite slots; imported images use
 * atomic, app-private files. Existing preferences are retained during migration.
 */
class ArchitectPlanStore(private val context: Context) {
    private val prefs = LocalDocuments(context, "architect_plan_v1")
    private val copies = UnreadableCopies(context)
    private val folder = File(context.filesDir, "architect").apply { mkdirs() }

    fun load(): ArchitectPlan = saved().plan

    /** False when the saved project has parts that could not be read. */
    fun isIntact(): Boolean = saved().intact

    private fun saved(): SavedPlan = prefs.getString("plan", null)?.let(ArchitectPlanJson::read)
        ?: SavedPlan(ArchitectPlan(), intact = true)

    fun save(plan: ArchitectPlan) {
        require(plan.floors.isNotEmpty())
        val updated = ArchitectPlanJson.write(plan)
        prefs.transaction {
            val previous = prefs.getString("plan", null)
            if (previous != null && !ArchitectPlanJson.read(previous).intact)
                copies.keep(UnreadableCopies.PROJECT, previous)
            check(prefs.edit().putString("plan", updated).commit()) {
                "Não foi possível salvar o projeto localmente"
            }
        }
    }

    fun saveImage(bitmap: Bitmap): String {
        // Unique file name; never overwrite a shared image used by a duplicated floor.
        val fileName = "planta_${System.currentTimeMillis()}_${SystemClock.elapsedRealtimeNanos()}.jpg"
        val file = File(folder, fileName)
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream)) { "Falha ao salvar imagem" }
            atomic.finishWrite(stream)
            check(file.isFile && file.length() > 0) { "Não foi possível concluir a gravação da planta." }
        } catch (error: Exception) { atomic.failWrite(stream); throw error }
        return fileName
    }

    fun readImage(fileName: String?): Bitmap? {
        if (fileName == null || fileName != File(fileName).name) return null
        val file = File(folder, fileName)
        if (!file.isFile) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }
}
