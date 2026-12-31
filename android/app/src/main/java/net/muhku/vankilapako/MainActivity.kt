package net.muhku.vankilapako

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.activity.result.contract.ActivityResultContracts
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.muhku.vankilapako.game.ApiClient
import net.muhku.vankilapako.game.BlockModel
import net.muhku.vankilapako.game.GameModel
import net.muhku.vankilapako.game.GuessResult
import net.muhku.vankilapako.game.KeystoreTokenStore
import net.muhku.vankilapako.game.Phase
import net.muhku.vankilapako.game.PushModel
import net.muhku.vankilapako.push.FirebasePhone
import net.muhku.vankilapako.push.PreferencesPushChoice
import net.muhku.vankilapako.push.PushService
import net.muhku.vankilapako.scene.GameScene
import net.muhku.vankilapako.ui.GameScreen

class MainActivity : ComponentActivity(), Choreographer.FrameCallback {
    private var scene: GameScene? = null
    private var model by mutableStateOf<GameModel?>(null)
    private var blocks by mutableStateOf<BlockModel?>(null)
    private var push by mutableStateOf<PushModel?>(null)
    private var enteredBlock = false
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        lifecycleScope.launch { push?.answer(allowed) }
    }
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
        setContent { GameScreen(model, blocks, push, surface, { veil }, lifecycleScope, ::togglePush) }

        lifecycleScope.launch {
            val scene = GameScene.create(assets, surface, ::isMotionReduced) { veil = it }
            this@MainActivity.scene = scene
            scene.awaitReady()
            val api = ApiClient(BuildConfig.BASE_URL)
            val tokens = KeystoreTokenStore(applicationContext)
            val model = GameModel(api, tokens, scene, ::vibrate)
            val blocks = BlockModel(
                api, tokens,
                onEntered = {
                    enteredBlock = true
                    model.refresh()
                },
                onDeleting = { model.paused = it },
                onDeleted = { push?.forget() },
                onExit = ::finishAndRemoveTask,
            )
            val push = PushModel(api, tokens, FirebasePhone(applicationContext), PreferencesPushChoice(applicationContext))
            this@MainActivity.push = push
            this@MainActivity.model = model
            this@MainActivity.blocks = blocks
            launch { model.load() }
            launch { refreshWhenResumed(model, blocks, push) }
            launch { refreshBlock(model, blocks, push) }
            launch { askAboutPush(model, blocks, push) }
            launch { refreshAtMidnight(model) }
        }
    }

    override fun onStart() {
        super.onStart()
        PushService.gameOpen = true
        getSystemService(NotificationManager::class.java).cancelAll()
    }

    override fun onStop() {
        PushService.gameOpen = false
        super.onStop()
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

    private suspend fun refreshWhenResumed(model: GameModel, blocks: BlockModel, push: PushModel) =
        // The game's own coroutine must outlive a pause, so it isn't started inside this block.
        repeatOnLifecycle(Lifecycle.State.RESUMED) {
            lifecycleScope.launch { model.refresh() }
            lifecycleScope.launch { push.resumed() }
            if (blocks.ui.value.known) lifecycleScope.launch { blocks.refresh() }
        }

    /** After the game has loaded, which may be as a new player, and when the day changes. */
    private suspend fun refreshBlock(model: GameModel, blocks: BlockModel, push: PushModel) =
        model.ui.map { (it.phase != Phase.Loading && it.phase != Phase.LoadFailed) to it.state?.date }
            .distinctUntilChanged()
            .collectLatest { (loaded) ->
                if (!loaded) return@collectLatest
                blocks.refresh()
                push.registerAgain()
            }

    /** Once, and only in a block, as only cell mates bring notifications: after joining, or when a deck ends. */
    private suspend fun askAboutPush(model: GameModel, blocks: BlockModel, push: PushModel) =
        combine(model.ui, blocks.ui) { game, block ->
            block.step == null && block.block != null && (game.phase == Phase.Finished || enteredBlock)
        }.distinctUntilChanged().collectLatest { now ->
            if (!now || !push.shouldAsk) return@collectLatest
            val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (granted) push.answer(true) else permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

    private fun togglePush() {
        lifecycleScope.launch {
            if (push?.toggle() != false) return@launch
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            )
        }
    }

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
