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
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.UnavailableException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen live capture: camera on top, message and buttons below. Owns the permission, the
 * ARCore session and the saving. Returns the id of the saved scan, or why the device cannot scan.
 */
internal abstract class LiveScanActivity<F : LiveScanFrame, R : LiveScanRenderer> : ComponentActivity() {
    companion object {
        const val EXTRA_SCAN_ID = "live_scan_id"
        const val EXTRA_PROBLEM = "live_scan_problem"
        private const val ASKED_INSTALL = "asked_install"
        private const val ASKED_PERMISSION = "asked_permission"
    }

    protected abstract val cameraDescription: String
    protected abstract val secondaryLabel: String
    protected open val secondaryDescription get() = secondaryLabel
    protected abstract val needsDepth: Boolean
    /** What to do when the device lacks ARCore or depth. */
    protected abstract val alternative: String
    protected abstract fun createOverlay(): LiveScanOverlay<F>
    protected abstract fun createRenderer(displayRotation: () -> Int, publish: (F) -> Unit): R
    protected abstract fun onPrimary(frame: F)
    protected abstract fun onSecondary()
    protected open fun onFinish() = Unit

    private val lime = Color.rgb(192, 245, 101)
    private val ink = Color.rgb(20, 37, 31)
    private val muted = Color.rgb(38, 57, 46)

    private lateinit var surface: GLSurfaceView
    private lateinit var renderer: R
    private lateinit var guide: LiveScanOverlay<F>
    private lateinit var measures: TextView
    private lateinit var status: TextView
    private lateinit var secondary: Button
    private lateinit var primary: Button
    private lateinit var finishing: Button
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
        guide = createOverlay()
        renderer = createRenderer({ display?.rotation ?: Surface.ROTATION_0 }) { frame ->
            runOnUiThread { if (running) show(frame) }
        }
        surface = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setPreserveEGLContextOnPause(true)
            setRenderer(this@LiveScanActivity.renderer)
            keepScreenOn = true
            contentDescription = cameraDescription
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ink)
        }
        root.addView(FrameLayout(this).apply {
            addView(surface, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(guide, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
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
            text = guide.frame.message
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(4), 0, dp(8))
        }
        addView(status)
        val actions = LinearLayout(context)
        button(actions, "Sair", 1f) { finish() }
        secondary = button(actions, secondaryLabel, 1.2f) { onSecondary() }
        primary = button(actions, guide.frame.primaryLabel, 1.6f) { onPrimary(guide.frame) }
        finishing = button(actions, "", 1.2f) { onFinish() }.apply { visibility = View.GONE }
        secondary.contentDescription = secondaryDescription
        secondary.isEnabled = false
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

    protected fun onRenderer(action: R.() -> Unit) = surface.queueEvent { renderer.action() }

    private fun show(frame: F) {
        guide.frame = frame
        if (saving) return
        setText(status, frame.message)
        setText(measures, frame.measures.orEmpty())
        measures.visibility = if (frame.measures == null) View.GONE else View.VISIBLE
        setText(primary, frame.primaryLabel)
        secondary.isEnabled = frame.secondaryEnabled
        setText(finishing, frame.finishLabel.orEmpty())
        finishing.visibility = if (frame.finishLabel == null) View.GONE else View.VISIBLE
        finishing.isEnabled = frame.finishEnabled
        enablePrimary(frame.primaryEnabled)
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

    /** Runs [store] in the background, then returns the id that it gives. */
    protected fun save(store: (Context) -> String) {
        if (saving) return
        saving = true
        enablePrimary(false)
        secondary.isEnabled = false
        finishing.isEnabled = false
        status.text = "Salvando…"
        lifecycleScope.launch {
            try {
                val id = withContext(Dispatchers.IO) { store(applicationContext) }
                setResult(RESULT_OK, Intent().putExtra(EXTRA_SCAN_ID, id))
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                saving = false
                AlertDialog.Builder(this@LiveScanActivity).setTitle("Não foi possível salvar")
                    .setMessage(e.localizedMessage ?: "Verifique o espaço livre e tente de novo.")
                    .setPositiveButton("Entendi", null).show()
            }
        }
    }

    protected fun scanName(kind: String): String =
        "$kind " + SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("pt-BR")).format(Date())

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
            leave("Este aparelho não tem suporte ao ARCore. $alternative")
        } catch (_: Exception) {
            status.text = "Não foi possível abrir a câmera. Feche outros apps que a estejam usando e tente de novo."
        }
    }

    /** Null while ARCore is being installed or when the device lacks the depth that the scanner needs. */
    private fun createSession(): Session? {
        if (ArCoreApk.getInstance().requestInstall(this, !askedForInstall) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
            askedForInstall = true
            status.text = "Instale ou atualize os Serviços do Google Play para RA."
            return null
        }
        val created = Session(this)
        try {
            val hasDepth = created.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
            if (needsDepth && !hasDepth) {
                created.close()
                leave("Este aparelho não calcula profundidade. $alternative")
                return null
            }
            created.configure(Config(created).apply {
                focusMode = Config.FocusMode.AUTO
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                if (hasDepth) depthMode = Config.DepthMode.AUTOMATIC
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
