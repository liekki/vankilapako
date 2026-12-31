package net.muhku.vankilapako

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.muhku.vankilapako.game.ApiClient
import net.muhku.vankilapako.game.BlockModel
import net.muhku.vankilapako.game.GameModel
import net.muhku.vankilapako.game.GuessResult
import net.muhku.vankilapako.game.KeystoreTokenStore
import net.muhku.vankilapako.game.Phase
import net.muhku.vankilapako.scene.GameScene
import net.muhku.vankilapako.ui.GameScreen

class MainActivity : ComponentActivity(), Choreographer.FrameCallback {
    private var scene: GameScene? = null
    private var model by mutableStateOf<GameModel?>(null)
    private var blocks by mutableStateOf<BlockModel?>(null)
    private var veil by mutableFloatStateOf(0f)
    private var lastFrame = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        WindowInsetsControllerCompat(window, window.decorView).run {
            hide(WindowInsetsCompat.Type.statusBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val surface = SurfaceView(this)
        setContent { GameScreen(model, blocks, surface, { veil }, lifecycleScope) }

        lifecycleScope.launch {
            val scene = GameScene.create(assets, surface, ::isMotionReduced) { veil = it }
            this@MainActivity.scene = scene
            scene.awaitReady()
            val api = ApiClient(BuildConfig.BASE_URL)
            val tokens = KeystoreTokenStore(applicationContext)
            val model = GameModel(api, tokens, scene, ::vibrate)
            val blocks = BlockModel(api, tokens, onEntered = model::refresh)
            this@MainActivity.model = model
            this@MainActivity.blocks = blocks
            launch { model.load() }
            launch { refreshWhenResumed(model, blocks) }
            launch { refreshBlock(model, blocks) }
            launch { refreshAtMidnight(model) }
        }
    }

    override fun onResume() {
        super.onResume()
        lastFrame = 0
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        Choreographer.getInstance().removeFrameCallback(this)
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        scene?.destroy()
        scene = null
    }

    override fun doFrame(frameTimeNanos: Long) {
        Choreographer.getInstance().postFrameCallback(this)
        val seconds = if (lastFrame == 0L) 0f else (frameTimeNanos - lastFrame) / 1e9f
        lastFrame = frameTimeNanos
        scene?.tick(seconds, frameTimeNanos)
    }

    private suspend fun refreshWhenResumed(model: GameModel, blocks: BlockModel) =
        // The game's own coroutine must outlive a pause, so it isn't started inside this block.
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            lifecycleScope.launch { model.refresh() }
            if (blocks.ui.value.known) lifecycleScope.launch { blocks.refresh() }
        }

    /** After the game has loaded, which may be as a new player, and when the day changes. */
    private suspend fun refreshBlock(model: GameModel, blocks: BlockModel) =
        model.ui.map { (it.phase != Phase.Loading && it.phase != Phase.LoadFailed) to it.state?.date }
            .distinctUntilChanged()
            .collectLatest { (loaded) -> if (loaded) blocks.refresh() }

    private suspend fun refreshAtMidnight(model: GameModel) =
        model.ui.map { it.countdown }.distinctUntilChanged().collectLatest { countdown ->
            if (countdown == null) return@collectLatest
            delay(countdown.remaining(System.currentTimeMillis()) + 1_000)
            while (true) {
                lifecycleScope.launch { model.refresh() }
                delay(10_000)
            }
        }

    private fun isMotionReduced() =
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    /** Correct guesses feel stronger as the streak grows. */
    private fun vibrate(result: GuessResult) {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val effect = when {
            !result.correct -> if (modern) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            result.state.streak <= 3 -> HapticFeedbackConstants.KEYBOARD_TAP
            result.state.streak <= 6 && modern -> HapticFeedbackConstants.CONFIRM
            else -> HapticFeedbackConstants.LONG_PRESS
        }
        window.decorView.performHapticFeedback(effect)
    }
}
