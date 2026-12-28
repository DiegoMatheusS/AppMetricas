package br.com.medidor.app.data

import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.DoorLeaf
import br.com.medidor.app.domain.DoorSwing
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanOpening
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanSide
import br.com.medidor.app.domain.PlanStair
import br.com.medidor.app.domain.PlanWall
import br.com.medidor.app.domain.RoomName
import org.json.JSONArray
import org.json.JSONObject

/** [intact] is false when part of the saved text was ignored because it could not be understood. */
internal data class SavedPlan(val plan: ArchitectPlan, val intact: Boolean)

/** JSON format of an architect project. One damaged wall does not hide the rest of the project. */
internal object ArchitectPlanJson {
    private const val VERSION = 7

    fun read(raw: String): SavedPlan = try {
        Reader().plan(JSONObject(raw))
    } catch (_: Exception) {
        SavedPlan(ArchitectPlan(), intact = false)
    }

    private class Reader {
        private var intact = true

        fun plan(obj: JSONObject): SavedPlan {
            // A newer app may have saved fields that this version would drop when saving again.
            if (obj.optInt("version", VERSION) > VERSION) intact = false
            val items = obj.getJSONArray("floors")
            val floors = (0 until items.length()).mapNotNull { index ->
                attempt { floor(items.getJSONObject(index), index) }
            }
            if (floors.isEmpty()) return SavedPlan(ArchitectPlan(), intact = false)
            val selected = obj.optInt("selected", 0).coerceIn(floors.indices)
            return SavedPlan(ArchitectPlan(floors, selected), intact)
        }

        private fun <T : Any> attempt(block: () -> T): T? = try { block() } catch (_: Exception) {
            intact = false
            null
        }

        private fun floor(f: JSONObject, index: Int): PlanFloor {
            val walls = mutableListOf<PlanWall>()
            // Openings refer to walls by position, so positions change when a wall is ignored.
            val positions = mutableMapOf<Int, Int>()
            f.items("walls").forEachIndexed { original, item ->
                attempt { PlanWall(point(item().getJSONObject("a")), point(item().getJSONObject("b"))) }?.let {
                    positions[original] = walls.size
                    walls += it
                }
            }
            val openings = f.items("openings").mapNotNull { item -> attempt { opening(item(), positions) } }
            val roomNames = f.items("rooms").mapNotNull { item ->
                attempt { RoomName(point(item().getJSONObject("at")), item().getString("name")) }
            }
            return PlanFloor(
                title = f.optString("title", "Andar ${index + 1}"),
                imageFile = f.optString("image").ifBlank { null },
                imageWidth = f.optInt("width"),
                imageHeight = f.optInt("height"),
                knownMeters = f.optDouble("knownMeters", 4.0),
                referenceStart = f.optionalPoint("refA"),
                referenceEnd = f.optionalPoint("refB"),
                wallHeightMeters = f.optDouble("wallHeightMeters", 2.7),
                walls = walls,
                openings = openings,
                offsetXMeters = f.optDouble("offsetXMeters", 0.0).takeIf { it.isFinite() } ?: 0.0,
                offsetYMeters = f.optDouble("offsetYMeters", 0.0).takeIf { it.isFinite() } ?: 0.0,
                rotationDegrees = f.optDouble("rotationDegrees", 0.0)
                    .takeIf { it.isFinite() && it in -180.0..180.0 } ?: 0.0,
                front = PlanSide.entries.firstOrNull { it.name == f.optString("front") },
                sheetWidthCm = f.optDouble("sheetWidthCm").takeIf { it.isFinite() && it in 1.0..200.0 },
                scaleEstimated = f.optBoolean("scaleEstimated"),
                roomNames = roomNames,
                movedByHand = f.optBoolean("movedByHand"),
                stair = f.optionalPoint("stairA")?.let { a -> f.optionalPoint("stairB")?.let { b -> PlanStair(a, b) } }
            )
        }

        private fun opening(op: JSONObject, positions: Map<Int, Int>) = PlanOpening(
            wallIndex = positions.getValue(op.getInt("wall")),
            type = OpeningType.valueOf(op.getString("type")),
            centerFraction = op.getDouble("center"),
            widthMeters = op.getDouble("width"),
            sillMeters = op.getDouble("sill"),
            heightMeters = op.getDouble("height"),
            // Who reads a leaf that a newer version added still gets the door.
            swing = op.optJSONObject("swing")?.let { swing ->
                attempt { DoorSwing(swing.getBoolean("hingeAtStart"), swing.getBoolean("toTheRight"), DoorLeaf.valueOf(swing.getString("leaf"))) }
            }
        )

        private fun JSONObject.items(name: String): List<() -> JSONObject> {
            if (!has(name)) return emptyList()
            val array = attempt { getJSONArray(name) } ?: return emptyList()
            return (0 until array.length()).map { index -> { array.getJSONObject(index) } }
        }

        private fun JSONObject.optionalPoint(name: String): PlanPoint? =
            if (!has(name) || isNull(name)) null else attempt { point(getJSONObject(name)) }

        private fun point(p: JSONObject) = PlanPoint(p.getDouble("x").toFloat(), p.getDouble("y").toFloat())
    }

    fun write(plan: ArchitectPlan): String = JSONObject().apply {
        put("version", VERSION)
        put("selected", plan.selectedFloor)
        put("floors", array(plan.floors, ::floor))
    }.toString()

    private fun <T> array(items: List<T>, write: (T) -> JSONObject) =
        JSONArray().also { target -> items.forEach { target.put(write(it)) } }

    private fun floor(f: PlanFloor) = JSONObject().apply {
        put("title", f.title)
        put("image", f.imageFile ?: "")
        put("width", f.imageWidth)
        put("height", f.imageHeight)
        put("knownMeters", f.knownMeters)
        put("wallHeightMeters", f.wallHeightMeters)
        put("offsetXMeters", f.offsetXMeters)
        put("offsetYMeters", f.offsetYMeters)
        put("rotationDegrees", f.rotationDegrees)
        f.front?.let { put("front", it.name) }
        f.sheetWidthCm?.let { put("sheetWidthCm", it) }
        if (f.scaleEstimated) put("scaleEstimated", true)
        if (f.movedByHand) put("movedByHand", true)
        f.referenceStart?.let { put("refA", point(it)) }
        f.referenceEnd?.let { put("refB", point(it)) }
        f.stair?.let { put("stairA", point(it.from)).put("stairB", point(it.to)) }
        put("walls", array(f.walls) { wall ->
            JSONObject().put("a", point(wall.start)).put("b", point(wall.end))
        })
        put("openings", array(f.openings) { op ->
            JSONObject().put("wall", op.wallIndex).put("type", op.type.name)
                .put("center", op.centerFraction).put("width", op.widthMeters)
                .put("sill", op.sillMeters).put("height", op.heightMeters)
                .putOpt("swing", op.swing?.let { swing ->
                    JSONObject().put("hingeAtStart", swing.hingeAtStart).put("toTheRight", swing.toTheRight).put("leaf", swing.leaf.name)
                })
        })
        put("rooms", array(f.roomNames) { JSONObject().put("name", it.name).put("at", point(it.at)) })
    }

    private fun point(p: PlanPoint) = JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble())
}
