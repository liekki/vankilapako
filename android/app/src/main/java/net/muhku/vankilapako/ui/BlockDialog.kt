package net.muhku.vankilapako.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.muhku.vankilapako.BuildConfig
import net.muhku.vankilapako.R
import net.muhku.vankilapako.game.Block
import net.muhku.vankilapako.game.BlockInput
import net.muhku.vankilapako.game.BlockModel
import net.muhku.vankilapako.game.BlockProblem
import net.muhku.vankilapako.game.BlockStep
import net.muhku.vankilapako.game.BlockStep.Confirm
import net.muhku.vankilapako.game.BlockUi
import net.muhku.vankilapako.game.Member
import net.muhku.vankilapako.game.MemberStatus

/** Opens the dialog. Looks the same when it can't be used, so that it doesn't flicker on every guess. */
@Composable
fun ColumnScope.OpenBlockButton(blocks: BlockModel, enabled: Boolean, scope: CoroutineScope) {
    val ui by blocks.ui.collectAsState()
    if (!ui.known) return
    BasicText(
        ui.block?.let { stringResource(R.string.block_title, it.name) } ?: stringResource(R.string.join_block),
        Modifier.align(Alignment.Start).padding(top = 12.dp)
            .testTag("openBlock")
            .clickable(enabled, role = Role.Button) { scope.launch { blocks.open() } }
            .block(Colors.night).padding(horizontal = 12.dp, vertical = 12.dp),
        pixelStyle(22),
    )
}

@Composable
fun BlockDialog(blocks: BlockModel, scope: CoroutineScope) {
    val ui by blocks.ui.collectAsState()
    val step = ui.step ?: return
    // A window of its own, so that the keyboard doesn't move the game behind it.
    Dialog(blocks::back, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }
                .background(Color.Black.copy(alpha = 0.5f)).safeDrawingPadding().padding(20.dp),
            Alignment.Center,
        ) {
            Column(
                Modifier.fillMaxWidth().testTag("blockDialog").block(Colors.night.copy(alpha = 0.97f)).padding(20.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
            ) {
                when (step) {
                    BlockStep.Start -> Start(ui, blocks, scope)
                    is BlockStep.Name -> Name(step, ui, blocks, scope)
                    is BlockStep.Settings -> Settings(step.confirming, ui, blocks, scope)
                    BlockStep.Deleted -> {
                        BasicText(stringResource(R.string.deleted), style = pixelStyle(28).copy(textAlign = TextAlign.Center))
                        DialogButton(R.string.close_game, Colors.steel, true, blocks::close)
                    }
                    BlockStep.Members -> ui.block?.let { Members(it, blocks) }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Start(ui: BlockUi, blocks: BlockModel, scope: CoroutineScope) {
    val submit = { scope.launch { blocks.submitCode() }; Unit }
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
    ) {
        TitleBar(stringResource(R.string.join_with_code), !ui.busy, blocks::openSettings)
        Field(ui.code, blocks::typeCode, "code", stringResource(R.string.join_code), KeyboardCapitalization.Characters, submit)
        Problem(ui.problem)
        DialogButton(R.string.next, Colors.correct, !ui.busy && BlockInput.code(ui.code) != null, submit)
        BasicText(stringResource(R.string.or), style = pixelStyle(22))
        DialogButton(R.string.create_block, Colors.steel, !ui.busy, blocks::startCreating)
        TextButton(R.string.close, true, blocks::close)
    }
}

@Composable
private fun ColumnScope.Settings(confirming: Confirm?, ui: BlockUi, blocks: BlockModel, scope: CoroutineScope) {
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
    ) {
        Heading(stringResource(R.string.settings))
        when (confirming) {
            Confirm.LEAVE -> Confirmation(R.string.confirm_leave, R.string.leave, ui, blocks) { scope.launch { blocks.leave() } }
            Confirm.DELETE ->
                Confirmation(R.string.confirm_delete, R.string.delete, ui, blocks) { scope.launch { blocks.deletePlayer() } }
            null -> {
                val context = LocalContext.current
                if (ui.block != null) DialogButton(R.string.leave_block, Colors.steel, true, blocks::askToLeave)
                DialogButton(R.string.privacy_policy, Colors.steel, true) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.BASE_URL + "/tietosuoja")))
                    } catch (_: ActivityNotFoundException) {
                        // A phone without a browser.
                    }
                }
                DialogButton(R.string.delete_data, Colors.cardRed, true, blocks::askToDelete)
                DialogButton(R.string.back, Colors.steel, true, blocks::back)
            }
        }
    }
}

@Composable
private fun Confirmation(question: Int, action: Int, ui: BlockUi, blocks: BlockModel, confirm: () -> Unit) {
    BasicText(stringResource(question), style = pixelStyle(24).copy(textAlign = TextAlign.Center))
    Problem(ui.problem)
    DialogButton(action, Colors.cardRed, !ui.busy, confirm)
    DialogButton(R.string.cancel, Colors.steel, !ui.busy, blocks::back)
}

@Composable
private fun ColumnScope.Name(step: BlockStep.Name, ui: BlockUi, blocks: BlockModel, scope: CoroutineScope) {
    val submit = { scope.launch { blocks.submitName() }; Unit }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally,
    ) {
        step.target?.let { Heading(stringResource(R.string.block_title, it.blockName)) }
        val question = stringResource(R.string.your_name)
        BasicText(question, style = pixelStyle(28))
        Field(ui.name, blocks::typeName, "name", question, KeyboardCapitalization.Words, submit, Modifier.focusRequester(focus))
        if (ui.problem == null) BasicText(stringResource(R.string.name_hint), style = pixelStyle(20)) else Problem(ui.problem)
        DialogButton(R.string.done, Colors.correct, !ui.busy && BlockInput.name(ui.name) != null, submit)
        TextButton(R.string.cancel, !ui.busy, blocks::back)
    }
}

@Composable
private fun ColumnScope.Members(block: Block, blocks: BlockModel) {
    TitleBar(stringResource(R.string.block_title, block.name), true, blocks::openSettings)
    Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())) {
        block.members.forEach { MemberRow(it, block.goal) }
    }
    val spelled = block.code.toList().joinToString(" ")
    Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(stringResource(R.string.join_code), style = pixelStyle(20))
        BasicText(block.code, Modifier.testTag("blockCode").semantics { contentDescription = spelled }, pixelStyle(44, Colors.gold))
    }
    val context = LocalContext.current
    val message = stringResource(R.string.share_message, block.name, block.code)
    DialogButton(R.string.share_code, Colors.correct, true) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
        context.startActivity(Intent.createChooser(send, null))
    }
    DialogButton(R.string.close, Colors.steel, true, blocks::close)
}

@Composable
private fun MemberRow(member: Member, goal: Int) {
    val (text, color) = when (member.status) {
        MemberStatus.NOT_STARTED -> stringResource(R.string.not_started) to Colors.paper.copy(alpha = 0.65f)
        MemberStatus.PLAYING -> stringResource(R.string.in_progress, member.bestStreak, goal) to Colors.paper
        MemberStatus.OUT -> stringResource(R.string.caught, member.bestStreak) to Colors.caught
        MemberStatus.ESCAPED -> stringResource(R.string.got_away) to Colors.gold
    }
    Column(Modifier.fillMaxWidth().testTag("member").semantics(mergeDescendants = true) {}.padding(vertical = 6.dp)) {
        BasicText(if (member.you) stringResource(R.string.you, member.name) else member.name, style = pixelStyle(27))
        BasicText(text, style = pixelStyle(21, color))
    }
}

/** The heading, with a gear in the corner for the settings. */
@Composable
private fun TitleBar(text: String, enabled: Boolean, openSettings: () -> Unit) = Box(Modifier.fillMaxWidth(), Alignment.Center) {
    Heading(text, Modifier.padding(horizontal = 44.dp))
    val label = stringResource(R.string.settings)
    Box(
        Modifier.align(Alignment.TopEnd).size(44.dp).testTag("settings")
            .clickable(enabled, role = Role.Button, onClick = openSettings)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { Gear(Modifier.size(27.dp)) }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) =
    BasicText(text, modifier.semantics { heading() }, pixelStyle(34).copy(textAlign = TextAlign.Center))

@Composable
private fun Problem(problem: BlockProblem?) {
    val text = when (problem ?: return) {
        BlockProblem.OFFLINE -> R.string.offline
        BlockProblem.UNKNOWN_CODE -> R.string.unknown_code
        BlockProblem.NAME_TAKEN -> R.string.name_taken
        BlockProblem.BLOCK_FULL -> R.string.block_full
    }
    BasicText(
        stringResource(text),
        Modifier.testTag("blockProblem").semantics { liveRegion = LiveRegionMode.Assertive },
        pixelStyle(22, Colors.caught).copy(textAlign = TextAlign.Center),
    )
}

@Composable
private fun Field(
    text: String,
    onChange: (String) -> Unit,
    tag: String,
    label: String,
    capitals: KeyboardCapitalization,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) = BasicTextField(
    text,
    onChange,
    modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = label }
        .block(Colors.cardBlack).padding(horizontal = 16.dp, vertical = 12.dp),
    textStyle = pixelStyle(34).copy(textAlign = TextAlign.Center),
    singleLine = true,
    keyboardOptions = KeyboardOptions(capitals, autoCorrectEnabled = false, keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions { onDone() },
    cursorBrush = SolidColor(Colors.gold),
)

@Composable
private fun DialogButton(text: Int, color: Color, enabled: Boolean, onClick: () -> Unit) =
    BlockButton(stringResource(text), color, Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f), enabled, maxLines = 2, onClick = onClick)

@Composable
private fun TextButton(text: Int, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 4.dp),
    Alignment.Center,
) { BasicText(stringResource(text), style = pixelStyle(21)) }
