package br.com.medidor.app.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import br.com.medidor.app.domain.OpeningMagnet
import br.com.medidor.app.domain.OpeningModel
import br.com.medidor.app.domain.OpeningPiece
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanOpening
import br.com.medidor.app.domain.pointAt
import br.com.medidor.app.domain.segment

/** A door or window under the finger. [from] is what it was in its wall, for one that was already on the plan. */
internal data class HeldOpening(
    val piece: OpeningPiece, val finger: Offset,
    /** From the finger to the middle of the opening. */
    val grip: Offset,
    val from: PlanOpening? = null, val moved: Boolean = from == null
) {
    val middle get() = finger + grip
}

/**
 * Doors and windows being dragged to the walls, in positions of the root of the screen.
 * [reach] is how near a wall pulls them and [lift] how far above the finger the ones of the palette stay, to be seen.
 */
@Stable
internal class OpeningHand(private val reach: Float, private val lift: Float) {
    var held by mutableStateOf<HeldOpening?>(null); private set
    /** Chosen with a tap; the next touch on a wall places it. */
    var armed by mutableStateOf<OpeningModel?>(null); private set
    private var selection by mutableStateOf<PlanOpening?>(null)

    /** Null as soon as the opening is not on the floor anymore, whatever took it away. */
    fun selected(floor: PlanFloor): PlanOpening? = selection?.takeIf { it in floor.openings }

    fun select(opening: PlanOpening?) {
        selection = opening
        armed = null
    }

    fun arm(model: OpeningModel) {
        armed = model.takeIf { it != armed }
        selection = null
    }

    fun take(model: OpeningModel, finger: Offset) {
        select(null)
        held = HeldOpening(model.piece, finger, Offset(0f, -lift))
    }

    /** Takes the opening under a touch out of its wall. */
    fun take(floor: PlanFloor, touch: PlanTouch, finger: Offset, view: PlanViewState): Boolean {
        val opening = OpeningMagnet.at(floor, touch.point, touch.tolerance)?.let(floor.openings::get) ?: return false
        val center = floor.pointAt(floor.segment(floor.walls[opening.wallIndex]).at(opening.centerFraction)) ?: return false
        val middle = view.screen(center) ?: return false
        select(opening)
        held = HeldOpening(OpeningPiece.of(opening), finger, middle - finger, opening)
        return true
    }

    /** [start] is where the finger was when it took the opening: a hand that only trembles moves nothing. */
    fun move(finger: Offset, start: Offset) {
        held = held?.let { it.copy(finger = finger, moved = it.moved || (finger - start).getDistance() > reach / 4) }
    }

    fun release() { held = null }

    /** The floor with the wall whole again where the opening was. */
    fun without(floor: PlanFloor): PlanFloor = held?.from?.let { floor.copy(openings = floor.openings - it) } ?: floor

    /** Where the wall would be cut if the finger let go now. */
    fun target(floor: PlanFloor, view: PlanViewState): PlanOpening? {
        val held = held ?: return null
        if (!held.moved) return held.from
        val touch = view.touch(held.middle, reach) ?: return null
        return OpeningMagnet.snap(without(floor), held.piece, touch.point, touch.tolerance)
    }

    /** Null when nothing is armed or no wall near the touch has room for it. */
    fun placeArmed(floor: PlanFloor, touch: PlanTouch): PlanOpening? =
        armed?.let { OpeningMagnet.snap(floor, it.piece, touch.point, touch.tolerance) }
}

/** What happens to the plan when the finger lets go. */
internal fun PlanEditorState.drop(hand: OpeningHand, view: PlanViewState) {
    val from = (hand.held ?: return).from
    val target = hand.target(floor, view)
    hand.release()
    when {
        target != null && target == from -> Unit
        target != null -> put(target, from, hand)
        from == null -> message = "Solte em cima ou perto de uma parede com espaço livre."
        edit(floor.copy(openings = floor.openings - from)) ->
            message = "${from.type.label} retirada. Para trazer de volta, toque em Desfazer."
    }
}

/** Saves an opening, in the place of [old] when it only changed, and leaves it selected. */
internal fun PlanEditorState.put(opening: PlanOpening, old: PlanOpening?, hand: OpeningHand) {
    val next = if (old == null) floor.openings + opening else floor.openings.map { if (it == old) opening else it }
    if (edit(floor.copy(openings = next))) hand.select(opening)
}
