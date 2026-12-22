package br.com.medidor.app.ui

import android.content.Context
import android.content.Intent
import br.com.medidor.app.data.LocalHistory
import br.com.medidor.app.data.ObjectScanStore
import br.com.medidor.app.domain.ObjectScanInfo
import br.com.medidor.app.domain.ScanText

/** Live capture of one object while the person walks around it. */
internal class ObjectScanActivity : LiveScanActivity<ObjectScanFrame, ObjectScanRenderer>() {
    companion object {
        fun intent(context: Context) = Intent(context, ObjectScanActivity::class.java)
    }

    override val cameraDescription = "Câmera do scanner de objetos"
    override val secondaryLabel = "Recomeçar"
    override val needsDepth = true
    override val alternative = "Use o modo Por fotos."

    override fun createOverlay() = ObjectScanOverlay(this)
    override fun createRenderer(displayRotation: () -> Int, publish: (ObjectScanFrame) -> Unit) =
        ObjectScanRenderer(displayRotation, publish)

    override fun onSecondary() = onRenderer { restart() }

    override fun onPrimary(frame: ObjectScanFrame) = onRenderer {
        if (!frame.scanning) start()
        else finished()?.let { scan -> runOnUiThread { store(scan) } }
    }

    private fun store(scan: FinishedObjectScan) {
        val info = ObjectScanInfo(scanName("Objeto"), System.currentTimeMillis(), scan.result.box,
            scan.sidesSeen, scan.seenFromAbove)
        save { context ->
            ObjectScanStore(context).save(info, scan.result.points).also {
                LocalHistory(context).save("Objeto 3D",
                    "Estimativa: ${ScanText.summary(scan.result.box)} (C × L × A)")
            }
        }
    }
}
