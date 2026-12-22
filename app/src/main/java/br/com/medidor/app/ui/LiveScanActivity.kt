package br.com.medidor.app.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.ar.core.Config
import com.google.ar.core.Session
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen live capture: camera on top, message and buttons below. Owns the saving. Returns the
 * id of the saved scan, or why the device cannot scan.
 */
internal abstract class LiveScanActivity<F : LiveScanFrame, R : LiveScanRenderer> : ArCameraActivity<R>() {
    companion object {
        const val EXTRA_SCAN_ID = "live_scan_id"
        const val EXTRA_PROBLEM = "live_scan_problem"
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

    private lateinit var guide: LiveScanOverlay<F>
    private lateinit var measures: TextView
    private lateinit var status: TextView
    private lateinit var secondary: Button
    private lateinit var primary: Button
    private lateinit var finishing: Button
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        guide = createOverlay()
        createCamera(cameraDescription, createRenderer(::displayRotation) { frame ->
            runOnUiThread { if (running) show(frame) }
        })
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ink)
        }
        root.addView(FrameLayout(this).apply {
            addView(camera, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(guide, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(footer(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            root.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        setContentView(root)
        useDarkBars(root)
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

    override fun explain(message: String) { status.text = message }

    override fun onUnsupported() = leave("Este aparelho não tem suporte ao ARCore. $alternative")

    override fun configure(session: Session, config: Config): Boolean {
        val hasDepth = session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
        if (hasDepth) config.depthMode = Config.DepthMode.AUTOMATIC
        else if (needsDepth) leave("Este aparelho não calcula profundidade. $alternative")
        return hasDepth || !needsDepth
    }

    private fun leave(problem: String) {
        setResult(RESULT_CANCELED, Intent().putExtra(EXTRA_PROBLEM, problem))
        finish()
    }
}
