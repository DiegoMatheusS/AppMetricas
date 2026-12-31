package br.com.medidor.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.data.ArchitectProjectManager
import br.com.medidor.app.data.RoomScan
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.RoomFloor

/** Takes rooms measured in the 3D scanner to the plan editor. The scan itself is only read. */
internal object ScannedRooms {
    /** The current floor redrawn from the room, with its image already saved. */
    fun floor(storage: ArchitectPlanStore, scan: RoomScan, current: PlanFloor): PlanFloor {
        val floor = RoomFloor.convert(scan.shape, scan.name, current)
        val sheet = sheet(floor)
        return try { floor.copy(imageFile = storage.saveImage(sheet)) } finally { sheet.recycle() }
    }

    /** A project of its own, so that no other plan is touched. It becomes the active one. */
    fun newProject(context: Context, scan: RoomScan) {
        val floor = floor(ArchitectPlanStore(context), scan, PlanFloor("Térreo"))
        ArchitectProjectManager(context).start(ArchitectPlan(listOf(floor)), scan.name)
    }

    /** Squares of one meter, light enough to stay behind the walls. */
    private fun sheet(floor: PlanFloor): Bitmap {
        val image = Bitmap.createBitmap(floor.imageWidth, floor.imageHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            color = Color.rgb(222, 229, 225)
            strokeWidth = 2f
        }
        val (vertical, horizontal) = RoomFloor.grid(floor)
        vertical.forEach { canvas.drawLine(it, 0f, it, image.height.toFloat(), paint) }
        horizontal.forEach { canvas.drawLine(0f, it, image.width.toFloat(), it, paint) }
        return image
    }
}
