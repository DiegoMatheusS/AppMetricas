package br.com.medidor.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Surface
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.UnavailableException

/**
 * A screen with the ARCore camera. Owns the permission, the installation of ARCore and the session, which stops with
 * the screen and keeps what it already knows about the place. Each screen decides what goes around [camera].
 */
internal abstract class ArCameraActivity<R : LiveScanRenderer> : ComponentActivity() {
    private companion object {
        const val ASKED_INSTALL = "asked_install"
        const val ASKED_PERMISSION = "asked_permission"
    }

    protected lateinit var camera: GLSurfaceView
        private set
    private lateinit var renderer: R
    private var session: Session? = null
    /** False when the camera is off; what the renderer still sends is already out of date. */
    protected var running = false
        private set
    private var askedForInstall = false
    private var askedForPermission = false

    /** Says why there is no camera image. */
    protected abstract fun explain(message: String)

    /** The device does not have ARCore. */
    protected abstract fun onUnsupported()

    /** Completes [config], which already looks for horizontal surfaces. False when the device cannot do what the screen needs. */
    protected open fun configure(session: Session, config: Config): Boolean = true

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startSession() else explainPermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askedForInstall = savedInstanceState?.getBoolean(ASKED_INSTALL) == true
        askedForPermission = savedInstanceState?.getBoolean(ASKED_PERMISSION) == true
    }

    /** Has to be called in [onCreate]. */
    protected fun createCamera(description: String, renderer: R) {
        this.renderer = renderer
        camera = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setPreserveEGLContextOnPause(true)
            setRenderer(renderer)
            keepScreenOn = true
            contentDescription = description
        }
    }

    protected fun displayRotation(): Int = display?.rotation ?: Surface.ROTATION_0

    protected fun onRenderer(action: R.() -> Unit) = camera.queueEvent { renderer.action() }

    /** Light icons for the bars of the system, over the dark background of the camera screens. */
    protected fun useDarkBars(root: View) = WindowCompat.getInsetsController(window, root).run {
        isAppearanceLightStatusBars = false
        isAppearanceLightNavigationBars = false
    }

    override fun onResume() {
        super.onResume()
        when {
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> startSession()
            !askedForPermission -> {
                askedForPermission = true
                cameraPermission.launch(Manifest.permission.CAMERA)
            }
            else -> explainPermission()
        }
    }

    private fun explainPermission() = explain("Permita o acesso à câmera nos ajustes do Android.")

    private fun startSession() {
        if (running || isFinishing) return
        try {
            val current = session ?: createSession() ?: return
            session = current
            current.resume()
            renderer.session = current
            running = true
            camera.onResume()
        } catch (_: UnavailableException) {
            onUnsupported()
        } catch (_: Exception) {
            explain("Não foi possível abrir a câmera. Feche outros apps que a estejam usando e tente de novo.")
        }
    }

    /** Null while ARCore is being installed or when [configure] refuses the device. */
    private fun createSession(): Session? {
        if (ArCoreApk.getInstance().requestInstall(this, !askedForInstall) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
            askedForInstall = true
            explain("Instale ou atualize os Serviços do Google Play para RA.")
            return null
        }
        val created = Session(this)
        try {
            if (apply(created)) return created
        } catch (e: Exception) {
            created.close()
            throw e
        }
        created.close()
        return null
    }

    private fun apply(session: Session): Boolean {
        val config = Config(session).apply {
            focusMode = Config.FocusMode.AUTO
            planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
        }
        return configure(session, config).also { if (it) session.configure(config) }
    }

    /** Asks for the settings of [configure] again. */
    protected fun reconfigure() {
        session?.let(::apply)
    }

    override fun onPause() {
        if (running) {
            running = false
            camera.onPause()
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
