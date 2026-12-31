package br.com.medidor.app.data

import android.content.Context
import br.com.medidor.app.domain.ArchitectPlan
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ArchitectProjectItem(val id: String, val name: String)

/** A project and what is in it. [intact] is false when part of it could not be read. */
data class SavedProject(val item: ArchitectProjectItem, val plan: ArchitectPlan, val intact: Boolean, val active: Boolean) {
    val isEmpty: Boolean get() = intact && plan.floors.size == 1 && plan.floors.all { it.imageFile == null && it.walls.isEmpty() }
}

/**
 * Non-destructive multi-project layer over ArchitectPlanStore's original
 * "plan" document slot. That slot is always the active document,
 * including for the AR Activity, while inactive documents are snapshots.
 *
 * The old single-document key is NOT deleted during migration. Project
 * switching copies the active JSON and changes the active ID in one commit.
 * Project images are app-private and shared by duplicates, so deleting a
 * project intentionally leaves orphaned image files for a later safe GC.
 */
class ArchitectProjectManager(private val context: Context) {
    private val prefs = LocalDocuments(context, "architect_plan_v1")
    private val indexKey = "project_index_v1"
    private val activeKey = "active_project_v1"
    private fun archive(id: String) = "project_snapshot_$id"

    private fun parseIndex(json: String): List<ArchitectProjectItem> {
        val array = JSONArray(json)
        return (0 until array.length()).map { i ->
            val entry = array.getJSONObject(i)
            ArchitectProjectItem(entry.getString("id"), entry.getString("name"))
        }
    }

    private fun serializeIndex(items: List<ArchitectProjectItem>): String =
        JSONArray().also { array ->
            items.forEach { item ->
                array.put(JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                })
            }
        }.toString()

    private fun initialize() = prefs.transaction {
        if (prefs.contains(indexKey)) return@transaction
        val initial = listOf(ArchitectProjectItem("default", "Meu primeiro projeto"))
        check(prefs.edit().putString(indexKey, serializeIndex(initial))
            .putString(activeKey, "default").commit()) {
            "Não foi possível preparar a lista de projetos."
        }
    }

    fun list(): List<ArchitectProjectItem> {
        initialize()
        return parseIndex(requireNotNull(prefs.getString(indexKey, null)))
    }

    fun activeId(): String {
        val items = list()
        val value = prefs.getString(activeKey, "default")
        return items.firstOrNull { it.id == value }?.id
            ?: error("Projeto ativo não encontrado: $value")
    }

    private fun read(item: ArchitectProjectItem, active: Boolean): SavedProject {
        val raw = prefs.getString(if (active) "plan" else archive(item.id), null)
        val saved = raw?.let(ArchitectPlanJson::read) ?: SavedPlan(ArchitectPlan(), intact = true)
        return SavedProject(item, saved.plan, saved.intact, active)
    }

    /** The projects that have something in them: the open one, then the newest. */
    fun saved(): List<SavedProject> {
        val open = activeId()
        return list().asReversed().map { read(it, it.id == open) }.filterNot { it.isEmpty }.sortedByDescending { it.active }
    }

    /**
     * Opens a project for [plan], and no other plan is touched: an open project that is still empty receives it,
     * otherwise a new one does. With a [name] it is always a new one. Nothing changes if it cannot be saved.
     */
    fun start(plan: ArchitectPlan, name: String? = null): Unit = prefs.transaction {
        val items = list()
        val open = activeId()
        if (name != null || !read(items.first { it.id == open }, active = true).isEmpty) {
            check(items.size < MAX_PROJECTS) {
                "Já há $MAX_PROJECTS projetos. Exclua um no Editor, em Mais > Projeto."
            }
            create(name ?: nextName(items), copyCurrent = false)
        }
        ArchitectPlanStore(context).save(plan)
    }

    private fun nextName(items: List<ArchitectProjectItem>): String =
        generateSequence(items.size + 1) { it + 1 }.map { "Projeto $it" }.first { name -> items.none { it.name == name } }

    private fun cleanName(value: String): String =
        value.trim().also { require(it.isNotBlank() && it.length <= 60) {
            "Use um nome de projeto entre 1 e 60 caracteres."
        } }

    fun rename(id: String, name: String) = prefs.transaction {
        val safe = cleanName(name)
        val items = list()
        require(items.any { it.id == id }) { "Projeto não encontrado." }
        val updated = items.map { if (it.id == id) it.copy(name = safe) else it }
        check(prefs.edit().putString(indexKey, serializeIndex(updated)).commit()) {
            "Não foi possível renomear o projeto."
        }
    }

    /** Creates a new empty project or an exact copy of the current project's JSON. */
    fun create(name: String, copyCurrent: Boolean): ArchitectProjectItem = prefs.transaction {
        val safe = cleanName(name)
        val items = list()
        require(items.size < MAX_PROJECTS) { "Limite de $MAX_PROJECTS projetos locais atingido." }
        val previous = activeId()
        val next = ArchitectProjectItem(UUID.randomUUID().toString(), safe)
        val currentPayload = prefs.getString("plan", null)
        val editor = prefs.edit()
            .putString(indexKey, serializeIndex(items + next))
            .putString(activeKey, next.id)
        if (currentPayload == null) editor.remove(archive(previous))
        else editor.putString(archive(previous), currentPayload)
        if (copyCurrent && currentPayload != null) editor.putString("plan", currentPayload)
        else editor.remove("plan")
        check(editor.commit()) { "Não foi possível criar o projeto." }
        next
    }

    fun select(id: String) = prefs.transaction {
        if (id == activeId()) return@transaction
        val items = list()
        require(items.any { it.id == id }) { "Projeto não encontrado." }
        val previous = activeId()
        val currentPayload = prefs.getString("plan", null)
        val nextPayload = prefs.getString(archive(id), null)
        val editor = prefs.edit().putString(activeKey, id)
        if (currentPayload == null) editor.remove(archive(previous))
        else editor.putString(archive(previous), currentPayload)
        if (nextPayload == null) editor.remove("plan")
        else editor.putString("plan", nextPayload)
        check(editor.commit()) { "Não foi possível abrir o projeto." }
    }

    fun delete(id: String) = prefs.transaction {
        val items = list()
        require(items.size > 1) { "Não é permitido apagar o último projeto." }
        require(items.any { it.id == id }) { "Projeto não encontrado." }
        val updated = items.filterNot { it.id == id }
        val editor = prefs.edit()
            .putString(indexKey, serializeIndex(updated))
            .remove(archive(id))
        if (id == activeId()) {
            val next = updated.first()
            val snapshot = prefs.getString(archive(next.id), null)
            editor.putString(activeKey, next.id)
            if (snapshot != null) editor.putString("plan", snapshot)
            else editor.remove("plan")
        }
        check(editor.commit()) { "Não foi possível excluir o projeto." }
    }

    private companion object { const val MAX_PROJECTS = 20 }
}
