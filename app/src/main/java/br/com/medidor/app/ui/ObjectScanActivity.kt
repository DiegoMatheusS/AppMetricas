package br.com.medidor.app.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Surface
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import br.com.medidor.app.data.LocalHistory
import br.com.medidor.app.data.ObjectScanStore
import br.com.medidor.app.domain.ObjectScanInfo
import br.com.medidor.app.domain.ObjectScanText
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.UnavailableException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Full-screen live capture of one object. Returns the id of the saved scan. */
internal class ObjectScanActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SCAN_ID = "object_scan_id"
        const val EXTRA_PROBLEM = "object_scan_problem"
        private const val ASKED_INSTALL = "asked_install"
        private const val ASKED_PERMISSION = "asked_permission"
        fun intent(context: Context) = Intent(context, ObjectScanActivity::class.java)
    }

    private val lime = Color.rgb(192, 245, 101)
    private val ink = Color.rgb(20, 37, 31)
    private val muted = Color.rgb(38, 57, 46)

    private lateinit var surface: GLSurfaceView
    private lateinit var renderer: ObjectScanRenderer
    private lateinit var overlay: ObjectScanOverlay
    private lateinit var measures: TextView
    private lateinit var status: TextView
    private lateinit var restart: Button
    private lateinit var primary: Button
    private var session: Session? = null
    private var running = false
    private var saving = false
    private var askedForInstall = false
    private var askedForPermission = false

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startSession() else showPermissionMessage()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askedForInstall = savedInstanceState?.getBoolean(ASKED_INSTALL) == true
        askedForPermission = savedInstanceState?.getBoolean(ASKED_PERMISSION) == true
        overlay = ObjectScanOverlay(this)
        renderer = ObjectScanRenderer({ display?.rotation ?: Surface.ROTATION_0 }) { frame ->
            runOnUiThread { if (running) show(frame) }
        }
        surface = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setPreserveEGLContextOnPause(true)
            setRenderer(this@ObjectScanActivity.renderer)
            keepScreenOn = true
            contentDescription = "Câmera do scanner de objetos"
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ink)
        }
        root.addView(FrameLayout(this).apply {
            addView(surface, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(footer(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        setContentView(root)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    private fun footer() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        measures = text(21f).apply {
            typeface = Typeface.DEFAULT_BOLD
            visibility = View.GONE
        }
        addView(measures)
        status = text(15f).apply {
            minLines = 2
            text = ObjectScanFrame().message
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(4), 0, dp(8))
        }
        addView(status)
        val actions = LinearLayout(context)
        button(actions, "Voltar", 1f) { finish() }
        restart = button(actions, "Recomeçar", 1.2f) { surface.queueEvent { renderer.restart() } }
        primary = button(actions, "Começar", 1.4f) {
            if (overlay.frame.scanning) confirmFinish() else surface.queueEvent { renderer.start() }
        }
        restart.isEnabled = false
        primary.isEnabled = false
        addView(actions)
    }

    private fun text(size: Float) = TextView(this).apply {
        textSize = size
        setTextColor(Color.WHITE)
    }

    private fun button(row: LinearLayout, title: String, weight: Float, action: () -> Unit) = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 15f
        maxLines = 1
        minWidth = 0
        setPadding(dp(6), 0, dp(6), 0)
        backgroundTintList = ColorStateList.valueOf(muted)
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(Color.argb(110, 255, 255, 255), Color.WHITE)))
        setOnClickListener { action() }
        row.addView(this, LinearLayout.LayoutParams(0, dp(54), weight).apply { setMargins(dp(3), 0, dp(3), 0) })
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun show(frame: ObjectScanFrame) {
        overlay.frame = frame
        if (saving) return
        setText(status, frame.message)
        setText(measures, frame.box?.let(ObjectScanText::summary).orEmpty())
        measures.visibility = if (frame.box == null) View.GONE else View.VISIBLE
        setText(primary, if (frame.scanning) "Concluir" else "Começar")
        restart.isEnabled = frame.scanning
        enablePrimary(if (frame.scanning) frame.canFinish else frame.canStart)
    }

    private fun setText(target: TextView, value: String) {
        if (target.text.toString() != value) target.text = value
    }

    private fun enablePrimary(enabled: Boolean) {
        if (primary.isEnabled == enabled) return
        primary.isEnabled = enabled
        primary.backgroundTintList = ColorStateList.valueOf(if (enabled) lime else muted)
        primary.setTextColor(if (enabled) ink else Color.argb(110, 255, 255, 255))
    }

    private fun confirmFinish() {
        saving = true
        enablePrimary(false)
        restart.isEnabled = false
        status.text = "Salvando o objeto…"
        surface.queueEvent {
            val scan = renderer.finished()
            runOnUiThread { if (scan == null) saving = false else save(scan) }
        }
    }

    private fun save(scan: FinishedObjectScan) {
        lifecycleScope.launch {
            try {
                val now = Date()
                val name = "Objeto " + SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("pt-BR")).format(now)
                val info = ObjectScanInfo(name, now.time, scan.result.box, scan.sidesSeen, scan.seenFromAbove)
                val id = withContext(Dispatchers.IO) {
                    ObjectScanStore(applicationContext).save(info, scan.result.points).also {
                        LocalHistory(applicationContext).save("Objeto 3D",
                            "Estimativa: ${ObjectScanText.summary(scan.result.box)} (C × L × A)")
                    }
                }
                setResult(RESULT_OK, Intent().putExtra(EXTRA_SCAN_ID, id))
                finish()
            } catch (e: Exception) {
                saving = false
                AlertDialog.Builder(this@ObjectScanActivity).setTitle("Objeto não salvo")
                    .setMessage(e.localizedMessage ?: "Verifique o espaço livre e tente de novo.")
                    .setPositiveButton("Entendi", null).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        when {
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> startSession()
            !askedForPermission -> {
                askedForPermission = true
                cameraPermission.launch(Manifest.permission.CAMERA)
            }
            else -> showPermissionMessage()
        }
    }

    private fun showPermissionMessage() {
        status.text = "Permita o acesso à câmera nos ajustes do Android para escanear."
    }

    private fun startSession() {
        if (running || isFinishing) return
        try {
            val current = session ?: createSession() ?: return
            session = current
            current.resume()
            renderer.session = current
            running = true
            surface.onResume()
        } catch (_: UnavailableException) {
            leave("Este aparelho não tem suporte ao ARCore. Use o modo Por fotos.")
        } catch (_: Exception) {
            status.text = "Não foi possível abrir a câmera. Feche outros apps que a estejam usando e tente de novo."
        }
    }

    /** Null while ARCore is being installed or when the device cannot estimate depth. */
    private fun createSession(): Session? {
        if (ArCoreApk.getInstance().requestInstall(this, !askedForInstall) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
            askedForInstall = true
            status.text = "Instale ou atualize os Serviços do Google Play para RA."
            return null
        }
        val created = Session(this)
        try {
            if (!created.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                created.close()
                leave("Este aparelho não calcula profundidade. Use o modo Por fotos.")
                return null
            }
            created.configure(Config(created).apply {
                focusMode = Config.FocusMode.AUTO
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                depthMode = Config.DepthMode.AUTOMATIC
            })
            return created
        } catch (e: Exception) {
            created.close()
            throw e
        }
    }

    private fun leave(problem: String) {
        setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_PROBLEM, problem))
        finish()
    }

    override fun onPause() {
        if (running) {
            running = false
            surface.onPause()
            renderer.session = null
            session?.pause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        renderer.release()
        session?.close()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(ASKED_INSTALL, askedForInstall)
        outState.putBoolean(ASKED_PERMISSION, askedForPermission)
        super.onSaveInstanceState(outState)
    }
}
