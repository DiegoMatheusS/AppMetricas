package br.com.medidor.app.data

import android.content.Context
import android.util.AtomicFile
import br.com.medidor.app.domain.ObjectScanCodec
import br.com.medidor.app.domain.ObjectScanInfo
import br.com.medidor.app.domain.ObjectScanResult
import br.com.medidor.app.domain.ScanPoints
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID

internal data class SavedObjectScan(val id: String, val info: ObjectScanInfo)

/** Object scans kept on the device, one atomic file each. */
internal class ObjectScanStore(context: Context) {
    companion object { const val MAX_SCANS = 30 }

    private val folder = File(context.filesDir, "object_scans").apply { mkdirs() }
    private fun file(id: String) = AtomicFile(File(folder, "${UUID.fromString(id)}.scan"))

    val isFull: Boolean get() = ids().size >= MAX_SCANS

    private fun ids(): List<String> = folder.listFiles().orEmpty()
        .filter { it.name.endsWith(".scan") }.map { it.name.removeSuffix(".scan") }

    /** Newest first. Unreadable files are skipped, never deleted. */
    fun list(): List<SavedObjectScan> = ids().mapNotNull { id ->
        runCatching {
            SavedObjectScan(id, DataInputStream(file(id).openRead().buffered()).use(ObjectScanCodec::readInfo))
        }.getOrNull()
    }.sortedByDescending { it.info.createdAt }

    fun read(id: String): ObjectScanResult? = runCatching {
        DataInputStream(file(id).openRead().buffered()).use(ObjectScanCodec::read)
            .let { (info, points) -> ObjectScanResult(info.box, points) }
    }.getOrNull()

    fun save(info: ObjectScanInfo, points: ScanPoints): String {
        check(!isFull) { "Limite de $MAX_SCANS objetos atingido. Exclua um para continuar." }
        val id = UUID.randomUUID().toString()
        write(id, info, points)
        return id
    }

    fun rename(id: String, name: String) {
        val clean = name.trim()
        require(clean.length in 1..60) { "Use um nome de 1 a 60 caracteres." }
        val (info, points) = DataInputStream(file(id).openRead().buffered()).use(ObjectScanCodec::read)
        write(id, info.copy(name = clean), points)
    }

    fun delete(id: String) = file(id).delete()

    private fun write(id: String, info: ObjectScanInfo, points: ScanPoints) {
        val target = file(id)
        val stream = target.startWrite()
        try {
            val output = DataOutputStream(stream.buffered())
            ObjectScanCodec.write(info, points.limited(ObjectScanCodec.MAXIMUM_POINTS), output)
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
    }
}
