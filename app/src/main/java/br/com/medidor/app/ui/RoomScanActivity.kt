package br.com.medidor.app.ui

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import br.com.medidor.app.data.LocalHistory
import br.com.medidor.app.data.RoomScan
import br.com.medidor.app.data.RoomScanStore
import br.com.medidor.app.domain.ScanText

/** Live capture of a room, corner by corner. */
internal class RoomScanActivity : LiveScanActivity<RoomScanFrame, RoomScanRenderer>() {
    companion object {
        /** A click arrives when the finger leaves; the aim that counts is the one before the touch. */
        private const val TOUCH_MILLIS = 150L
        fun intent(context: Context) = Intent(context, RoomScanActivity::class.java)
    }

    override val cameraDescription = "Câmera do scanner de cômodos"
    override val secondaryLabel = "Voltar"
    override val secondaryDescription = "Retirar a última marca"
    override val needsDepth = false
    override val alternative = "Desenhe o cômodo no Modo Arquiteto."

    override fun createOverlay() = RoomScanOverlay(this)
    override fun createRenderer(displayRotation: () -> Int, publish: (RoomScanFrame) -> Unit) =
        RoomScanRenderer(displayRotation, publish)

    override fun onSecondary() = onRenderer { undo() }

    override fun onPrimary(frame: RoomScanFrame) {
        val moment = SystemClock.elapsedRealtime() - TOUCH_MILLIS
        onRenderer { mark(moment) }
    }

    override fun onFinish() = onRenderer { finished()?.let { room -> runOnUiThread { store(room) } } }

    private fun store(room: FinishedRoom) {
        val scan = RoomScan(scanName("Cômodo"), System.currentTimeMillis(), room.shape, room.closingGap)
        save { context ->
            RoomScanStore(context).save(scan).also {
                LocalHistory(context).save("Cômodo 3D", listOfNotNull(
                    "Estimativa: ${ScanText.summary(room.shape)}", ScanText.count(room.shape.openings)).joinToString(" · "))
            }
        }
    }
}
