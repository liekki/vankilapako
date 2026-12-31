package net.muhku.vankilapako.ui

import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.muhku.vankilapako.BuildConfig
import net.muhku.vankilapako.R
import net.muhku.vankilapako.game.BlockModel
import net.muhku.vankilapako.game.Card
import net.muhku.vankilapako.game.CardColor
import net.muhku.vankilapako.game.Countdown
import net.muhku.vankilapako.game.GameModel
import net.muhku.vankilapako.game.GameState
import net.muhku.vankilapako.game.GameStatus
import net.muhku.vankilapako.game.GameUi
import net.muhku.vankilapako.game.Message
import net.muhku.vankilapako.game.Phase
import net.muhku.vankilapako.game.PushModel
import net.muhku.vankilapako.game.PushUi
import net.muhku.vankilapako.game.Suit
import net.muhku.vankilapako.game.canReset

/** The 3D scene with text and buttons on top. `scope` runs game actions, which must outlive the gesture. */
@Composable
fun GameScreen(model: GameModel?, blocks: BlockModel?, push: PushModel?, surface: SurfaceView, veil: () -> Float, scope: CoroutineScope, togglePush: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black).semantics { testTagsAsResourceId = true }) {
        AndroidView({ surface }, Modifier.fillMaxSize().clearAndSetSemantics {})
        if (veil() > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = veil())))
        if (model == null || blocks == null || push == null) {
            Column(Modifier.fillMaxSize().gamePadding(), horizontalAlignment = Alignment.CenterHorizontally) { Title() }
        } else {
            val ui by model.ui.collectAsState()
            Box(Modifier.fillMaxSize().swipes(model, scope).pointerInput(model) { detectTapGestures { model.skipIntro() } })
            Column(
                Modifier.fillMaxSize().gamePadding().padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Overlay(ui, model, blocks, push, scope, togglePush)
            }
            BlockDialog(blocks, scope)
            if (BuildConfig.SHOW_RESET) {
                ResetButton(ui.phase.canReset, Modifier.align(Alignment.TopEnd)) { scope.launch { model.reset() } }
            }
        }
    }
}

/** Clear of the system bars and camera. The cell block dialog's keyboard mustn't move the game behind it. */
@Composable
private fun Modifier.gamePadding() = windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime))

private fun Modifier.swipes(model: GameModel, scope: CoroutineScope) = pointerInput(model) {
    awaitEachGesture {
        // The tap handler for skipping the intro has already claimed this touch.
        val down = awaitFirstDown(requireUnconsumed = false)
        val velocity = VelocityTracker().apply { addPointerInputChange(down) }
        var offset = 0f
        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
            change.consume()
            offset = over
        } ?: return@awaitEachGesture
        fun follow(change: PointerInputChange) = model.drag(offset / size.width, (down.position.y - change.position.y) / size.width)
        follow(start)
        val released = drag(start.id) { change ->
            velocity.addPointerInputChange(change)
            offset += change.positionChange().x
            change.consume()
            follow(change)
        }
        // The system can take over the touch, for example to go back. That must never count as a guess.
        if (!released) {
            model.cancelDrag()
            return@awaitEachGesture
        }
        val speed = velocity.calculateVelocity().x / size.width
        scope.launch { model.release(offset / size.width, speed) }
    }
}

@Composable
private fun ColumnScope.Overlay(
    ui: GameUi, model: GameModel, blocks: BlockModel, push: PushModel, scope: CoroutineScope, togglePush: () -> Unit,
) {
    val state = ui.state
    when {
        ui.phase == Phase.Loading || ui.phase == Phase.LoadFailed || state == null -> {
            Title()
            Spacer(Modifier.weight(1f))
            if (ui.phase == Phase.LoadFailed) {
                Offline { scope.launch { model.retry() } }
            } else {
                BasicText(stringResource(R.string.loading), Modifier.padding(bottom = 32.dp), pixelStyle(24))
            }
        }
        ui.phase == Phase.Intro -> {
            Title()
            if (ui.message == Message.NEW_DAY) Banner(Message.NEW_DAY, state, Modifier.padding(top = 12.dp))
            Spacer(Modifier.weight(1f))
            BlockButton(stringResource(R.string.skip), Colors.steel, Modifier.padding(bottom = 16.dp)) { model.skipIntro() }
        }
        ui.phase == Phase.Finished -> {
            // Takes up the streak panel's room, so that the cell block button stays where it was.
            Box(Modifier.alpha(0f).clearAndSetSemantics {}) { Status(state) }
            OpenBlockButton(blocks, true, scope)
            Spacer(Modifier.weight(1f))
            val pushUi by push.ui.collectAsState()
            val inBlock = blocks.ui.collectAsState().value.block != null
            Ending(state, ui.countdown) { if (pushUi.available && inBlock) PushButton(pushUi, togglePush) }
        }
        else -> {
            Status(state)
            OpenBlockButton(blocks, ui.phase == Phase.Ready, scope)
            Spacer(Modifier.weight(1f))
            ui.message?.let { Banner(it, state, Modifier.padding(bottom = 16.dp)) }
            if (ui.phase is Phase.Retry) {
                Offline { scope.launch { model.retry() } }
            } else {
                Choices(ui) { scope.launch { model.choose(it) } }
            }
        }
    }
}

/** Only in debug builds. Below the streak panel, in the corner. */
@Composable
private fun ResetButton(enabled: Boolean, modifier: Modifier, reset: () -> Unit) {
    BasicText(
        "Nollaa",
        modifier.gamePadding().padding(top = 112.dp, end = 20.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .testTag("reset")
            .clickable(enabled, role = Role.Button, onClick = reset)
            .block(Colors.night).padding(horizontal = 12.dp, vertical = 12.dp),
        pixelStyle(20),
    )
}

@Composable
private fun Title() {
    BasicText(stringResource(R.string.app_name), Modifier.padding(top = 28.dp), pixelStyle(58, shadow = true), maxLines = 1)
}

@Composable
private fun Status(state: GameState) {
    Column(Modifier.padding(top = 12.dp).fillMaxWidth().block(Colors.night).padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            BasicText(stringResource(R.string.streak, state.streak, state.goal), Modifier.testTag("streak"), pixelStyle(32))
            BasicText(stringResource(R.string.cards_left, state.cardsLeft), Modifier.testTag("cardsLeft"), pixelStyle(22))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(state.goal) { i ->
                val color = if (i < state.streak) Colors.gold else Colors.paper.copy(alpha = 0.2f)
                Box(Modifier.weight(1f).height(8.dp).background(color))
            }
        }
    }
}

@Composable
private fun Banner(message: Message, state: GameState, modifier: Modifier) {
    val (text, color) = when (message) {
        Message.CORRECT -> stringResource(R.string.correct) to Colors.correct
        Message.WRONG -> stringResource(R.string.wrong) to Colors.cardRed
        Message.NEW_DAY -> stringResource(R.string.new_day) to Colors.steel
    }
    val card = state.lastCard
    val spoken = if (message == Message.NEW_DAY || card == null) {
        text
    } else {
        stringResource(R.string.spoken_result, spokenSuit(card.suit), spokenRank(card), text, state.streak)
    }
    BasicText(
        text,
        modifier.testTag("message")
            .semantics { liveRegion = LiveRegionMode.Assertive; contentDescription = spoken }
            .block(color).padding(horizontal = 16.dp, vertical = 10.dp),
        pixelStyle(28).copy(textAlign = TextAlign.Center),
    )
}

@Composable
private fun Choices(ui: GameUi, choose: (CardColor) -> Unit) {
    val waiting = (ui.phase as? Phase.Waiting)?.guess?.color
    Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
        BlockButton(
            stringResource(R.string.red), Colors.cardRed, Modifier.weight(1f).testTag("red"),
            enabled = ui.phase == Phase.Ready, lit = waiting == CardColor.RED || ui.dragOffset < -0.05f, arrow = Arrow.LEFT,
        ) { choose(CardColor.RED) }
        BlockButton(
            stringResource(R.string.black), Colors.cardBlack, Modifier.weight(1f).testTag("black"),
            enabled = ui.phase == Phase.Ready, lit = waiting == CardColor.BLACK || ui.dragOffset > 0.05f, arrow = Arrow.RIGHT,
        ) { choose(CardColor.BLACK) }
    }
}

@Composable
private fun Offline(retry: () -> Unit) {
    Column(
        Modifier.padding(bottom = 16.dp).block(Colors.night).padding(20.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
    ) {
        BasicText(
            stringResource(R.string.offline),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            pixelStyle(30),
        )
        BlockButton(stringResource(R.string.retry), Colors.steel, onClick = retry)
    }
}

@Composable
private fun Ending(state: GameState, countdown: Countdown?, below: @Composable () -> Unit) {
    Column(
        Modifier.padding(bottom = 24.dp).fillMaxWidth().testTag("ending").block(Colors.night).padding(20.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
    ) {
        if (state.status == GameStatus.ESCAPED) {
            BasicText(stringResource(R.string.escaped), style = pixelStyle(70, Colors.gold))
        } else {
            BasicText(stringResource(R.string.out), style = pixelStyle(32).copy(textAlign = TextAlign.Center))
        }
        BasicText(stringResource(R.string.escapes, state.escapes), style = pixelStyle(30))
        if (countdown != null) {
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(countdown) {
                while (true) {
                    now = System.currentTimeMillis()
                    delay(1000 - now % 1000)
                }
            }
            BasicText(stringResource(R.string.next_deck, countdown.text(now)), style = pixelStyle(25))
        }
        below()
    }
}

@Composable
private fun PushButton(ui: PushUi, toggle: () -> Unit) {
    if (ui.offline) {
        BasicText(
            stringResource(R.string.offline),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            pixelStyle(20, Colors.caught),
        )
    }
    Row(
        Modifier.testTag("push").alpha(if (ui.busy) 0.4f else 1f)
            .toggleable(ui.on, !ui.busy, Role.Checkbox) { toggle() }
            .block(Colors.steel).padding(horizontal = 14.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        BasicText(stringResource(if (ui.on) R.string.notifications_on else R.string.notifications_off), style = pixelStyle(21))
        CheckBox(ui.on)
    }
}

/** A square of pixels, with a cross of pixels when checked. */
@Composable
private fun CheckBox(checked: Boolean) = Canvas(Modifier.size(22.dp)) {
    val pixel = size.width / 11
    fun dot(x: Int, y: Int, w: Int, h: Int, color: Color) =
        drawRect(color, Offset(x * pixel, y * pixel), Size(w * pixel, h * pixel))
    dot(0, 0, 11, 11, Colors.paper)
    dot(1, 1, 9, 9, Colors.cardBlack)
    if (checked) {
        for (i in 2..7) {
            dot(i, i, 2, 2, Colors.gold)
            dot(9 - i, i, 2, 2, Colors.gold)
        }
    }
}

@Composable
private fun spokenSuit(suit: Suit) = stringResource(
    when (suit) {
        Suit.HEARTS -> R.string.hearts
        Suit.DIAMONDS -> R.string.diamonds
        Suit.SPADES -> R.string.spades
        Suit.CLUBS -> R.string.clubs
    },
)

@Composable
private fun spokenRank(card: Card) = when (card.rank) {
    "A" -> stringResource(R.string.ace)
    "J" -> stringResource(R.string.jack)
    "Q" -> stringResource(R.string.queen)
    "K" -> stringResource(R.string.king)
    else -> card.rank
}
