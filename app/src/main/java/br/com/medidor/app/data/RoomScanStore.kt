package br.com.medidor.app.data

import android.content.Context
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.RoomOpening
import br.com.medidor.app.domain.RoomPoint
import br.com.medidor.app.domain.RoomShape
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** [closingGap]: how far the first corner was from itself after the whole turn, in metres. */
internal data class RoomScan(val name: String, val createdAt: Long, val shape: RoomShape, val closingGap: Double)
internal data class SavedRoomScan(val id: String, val scan: RoomScan)

/** Room scans kept on the device, one document each. */
internal class RoomScanStore(context: Context) {
    companion object { const val MAX_SCANS = 30 }

    private val documents = LocalDocuments(context, "room_scans_v1")

    /** Newest first. Unreadable documents are skipped, never deleted. */
    fun list(): List<SavedRoomScan> = documents.all.mapNotNull { (id, value) ->
        runCatching { SavedRoomScan(id, read(value)) }.getOrNull()
    }.sortedByDescending { it.scan.createdAt }

    fun save(scan: RoomScan): String = documents.transaction {
        check(documents.all.size < MAX_SCANS) { "Limite de $MAX_SCANS cômodos atingido. Exclua um para continuar." }
        UUID.randomUUID().toString().also { documents.edit().putString(it, write(scan)).apply() }
    }

    fun rename(id: String, name: String) = documents.transaction {
        val clean = name.trim()
        require(clean.length in 1..60) { "Use um nome de 1 a 60 caracteres." }
        val current = read(checkNotNull(documents.getString(id, null)) { "Cômodo não encontrado." })
        documents.edit().putString(id, write(current.copy(name = clean))).apply()
    }

    fun delete(id: String) = documents.edit().remove(id).apply()

    private fun write(scan: RoomScan): String = JSONObject()
        .put("version", 1).put("name", scan.name).put("createdAt", scan.createdAt)
        .put("height", scan.shape.height).put("closingGap", scan.closingGap)
        .put("corners", JSONArray().also { array ->
            scan.shape.corners.forEach { array.put(JSONArray().put(it.x).put(it.z)) }
        })
        .put("openings", JSONArray().also { array ->
            scan.shape.openings.forEach {
                array.put(JSONObject().put("wall", it.wall).put("type", it.type.name).put("start", it.start)
                    .put("width", it.width).put("sill", it.sill).put("height", it.height))
            }
        }).toString()

    private fun read(value: String): RoomScan {
        val root = JSONObject(value)
        require(root.getInt("version") == 1)
        val corners = root.getJSONArray("corners")
        // Rooms saved before doors and windows existed do not have the list.
        val openings = root.optJSONArray("openings") ?: JSONArray()
        return RoomScan(root.getString("name"), root.getLong("createdAt"), RoomShape(
            List(corners.length()) { i -> corners.getJSONArray(i).let { RoomPoint(it.getDouble(0), it.getDouble(1)) } },
            root.getDouble("height"), List(openings.length()) { i -> opening(openings.getJSONObject(i)) }), root.getDouble("closingGap"))
    }

    private fun opening(value: JSONObject) = RoomOpening(value.getInt("wall"), OpeningType.valueOf(value.getString("type")),
        value.getDouble("start"), value.getDouble("width"), value.getDouble("sill"), value.getDouble("height"))
}
