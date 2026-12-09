package com.solidsketchapp.app.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.solidsketchapp.app.R

/** AI agents (owner 2026-12-02 / 12-03): the assistant as a chat, and its agents on the model (reference:
 *  docs/reference/ai_agents_reference.mp4; the input bar after the Claude app's). State only; the Editor runs the requests. */
class AiChat {
    sealed class Msg {
        class User(val text: String) : Msg()
        class Bot(val text: String) : Msg()
        /** The assistant's answer to a split: one chip per agent. */
        class Agents(val head: String, val agents: List<AiAgents.Agent>) : Msg()
        /** One line per agent at the end. */
        class Lines(val lines: List<String>) : Msg()
        /** A picture the user attached (a thumbnail in the chat). */
        class Picture(val image: ImageBitmap, val name: String) : Msg()
        /** AI team (docs/ai/IN-APP-AGENTS.md): the task list of a team run, live. */
        class Team(val team: AiTeam) : Msg()
        /** AI team: a status card (worker / reviewer / waiting on you). */
        class Status(val text: String) : Msg()
    }

    /** Something attached before Send: a file loaded into the model, or a picture. */
    class Attachment(val kind: Kind, val name: String, val uri: android.net.Uri?, val thumb: ImageBitmap? = null, val bytes: ByteArray? = null) {
        enum class Kind { FILE, PICTURE, PDF }
    }

    val msgs = mutableStateListOf<Msg>()
    val attachments = mutableStateListOf<Attachment>()
    var open by mutableStateOf(false)
    var input by mutableStateOf("")
    var busy by mutableStateOf(false)
    var plusOpen by mutableStateOf(false)
    /** The agents of the request running now (empty: none). */
    var agents by mutableStateOf<List<AiAgents.Agent>>(emptyList())
    /** Goes up on every agent change (recomposes the icons, chips and strip). */
    var tick by mutableIntStateOf(0)
    var splitAt by mutableLongStateOf(0L)
    var status by mutableStateOf("")
    /** AI team: on = the next requests go to the team (the Team button; opt-in only, owner 2026-12-06). */
    var teamMode by mutableStateOf(false)
    /** The team of the last team run (running or finished). */
    var team by mutableStateOf<AiTeam?>(null)
    /** The saved skills list is open (the Skills button). */
    var skillsOpen by mutableStateOf(false)
    var skills by mutableStateOf<List<AiTeamSkill>>(emptyList())
    /** Goes up to put the cursor in the text box and open the keyboard (a tap on the box does the same). */
    var focusTick by mutableIntStateOf(0)

    val running get() = agents.any { it.state != AiAgents.State.DONE && it.state != AiAgents.State.FAILED && it.state != AiAgents.State.CANCELLED }

    companion object {
        /** Right-to-left (Arabic) text: the assistant answers in the language the user wrote in. */
        fun arabic(s: String) = s.any { it in '؀'..'ۿ' || it in 'ݐ'..'ݿ' }
    }
}

// ---- colours: the reference video's marker (sampled from the 12 s frame), the assistant's dark sheet ----
val AI_CYAN = Color(0xFF21D2EE)          // the robot and the marker's inner outline
private val AI_MARK_FILL = Color(0xFF1B3A41)
private val AI_GLOW = Color(0xFF1D5D6A)
val AI_TEAL = Color(0xFF2EC4B6)
private val AI_PANEL = Color(0xFF1E2430)  // opaque (owner 2026-12-03)
private val AI_BAR = Color(0xFF2A3140)
private val AI_USER = Color(0xFF3B6FD8)
private val AI_BOT = Color(0xFF2B3140)
private val AI_RED = Color(0xFFE05555)
private val AI_GREY = Color(0xFF9AA6B8)

/** The reference video's robot (one vector drawable, R.drawable.ic_ai_robot), tinted. */
@Composable
fun AiRobot(modifier: Modifier, tint: Color = AI_CYAN) {
    Icon(painterResource(R.drawable.ic_ai_robot), contentDescription = "AI agent", modifier = modifier, tint = tint)
}

/** The agent marker of the reference: a rounded square with a soft teal glow, dark teal fill, bright inner outline,
 *  cyan robot. [state] colours the outline when an agent failed or was cancelled. */
@Composable
fun AiAgentMarker(size: Dp, outline: Color = AI_CYAN, robot: Color = AI_CYAN) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).background(AI_GLOW.copy(alpha = 0.75f), RoundedCornerShape(size * 0.27f)))
        Box(Modifier.size(size * 0.84f).background(AI_MARK_FILL, RoundedCornerShape(size * 0.2f))
            .border((size.value / 44f * 1.6f).dp, outline, RoundedCornerShape(size * 0.2f)), contentAlignment = Alignment.Center) {
            AiRobot(Modifier.size(size * 0.84f), robot)
        }
    }
}

/** The assistant's button of the reference: a black rounded square, thin grey border, white robot. */
@Composable
fun AiAssistantButton(size: Dp, onClick: (() -> Unit)?) {
    val m = Modifier.size(size).clip(RoundedCornerShape(size * 0.24f)).background(Color(0xFF1B1B1D)).border(1.dp, Color(0xFF4A4A4E), RoundedCornerShape(size * 0.24f))
    Box(if (onClick != null) m.clickable { onClick() }.testTag("ai-fab") else m, contentAlignment = Alignment.Center) {
        AiRobot(Modifier.size(size * 0.92f), Color(0xFFF0F0F0))
    }
}

private fun stateColor(a: AiAgents.Agent) = when (a.state) {
    AiAgents.State.DONE -> AI_CYAN
    AiAgents.State.FAILED, AiAgents.State.CANCELLED -> AI_RED
    else -> AI_GREY
}

private fun finished(a: AiAgents.Agent) = a.state.ordinal >= AiAgents.State.DONE.ordinal

internal fun mark(s: AiAgents.State) = when (s) {
    AiAgents.State.DONE -> "✓"; AiAgents.State.FAILED -> "✗"; AiAgents.State.CANCELLED -> "✕"
    AiAgents.State.THINKING -> "…"; else -> ""
}

/** One agent's chip ("Agent 1 · title"); long press cancels it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AiAgentChip(a: AiAgents.Agent, tick: Int, onCancel: (AiAgents.Agent) -> Unit, compact: Boolean = false, modifier: Modifier = Modifier) {
    @Suppress("UNUSED_VARIABLE") val t = tick
    Row(modifier.heightIn(min = 48.dp).background(Color(0xFF17202B), RoundedCornerShape(10.dp)).border(1.dp, if (finished(a)) stateColor(a) else AI_CYAN.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
        .combinedClickable(onClick = {}, onLongClick = { onCancel(a) }).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AiAgentMarker(28.dp, if (a.state == AiAgents.State.CANCELLED || a.state == AiAgents.State.FAILED) AI_RED else AI_CYAN)
        Column(Modifier.widthIn(max = if (compact) 110.dp else 240.dp)) {
            Text(if (compact) "Agent ${a.n}" else a.label, color = Color.White, fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(progress = { a.progress.toFloat() }, modifier = Modifier.width(if (compact) 72.dp else 120.dp).padding(top = 3.dp),
                color = if (finished(a)) stateColor(a) else AI_CYAN, trackColor = Color(0xFF33404F))
        }
        val m = mark(a.state)
        if (m.isNotEmpty()) Text(m, color = stateColor(a), fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** What the chat shows about the model (owner 2026-12-03): unpacking progress, loading, ready, or why not. */
class AiModelLine(val text: String, val ready: Boolean, val error: Boolean = false, val askFileAccess: Boolean = false, val genie: Boolean = false)

/** Send button rule. The LiteRT-LM model is not loaded in a Genie-bundle APK, so "/genie" (which loads the bundle) must be
 *  sendable then (owner's phone 2026-12-09: Send stayed grey, the hint said to type /genie). */
object AiSendRule {
    fun canSend(ready: Boolean, genieBundle: Boolean, busy: Boolean, input: String, hasAttachments: Boolean): Boolean {
        if (busy) return false
        val genieCmd = genieBundle && !hasAttachments && input.trim().startsWith("/genie")
        return (ready && (input.isNotBlank() || hasAttachments)) || genieCmd
    }
}

/** The chat sheet: opaque, header, model line, bubbles and the agents' chips, attachments, the "+" menu and the input bar
 *  (the Claude app's: a round Send on the left, the text box in the middle, "+" on the right). It sits above the
 *  navigation bar (3-button or gesture) and, while typing, right on top of the keyboard. */
@Composable
fun AiChatOverlay(chat: AiChat, model: AiModelLine, onSend: () -> Unit, onClose: () -> Unit, onCancel: (AiAgents.Agent) -> Unit,
                  onModel: () -> Unit, onPick: (String) -> Unit, onFileAccess: () -> Unit, team: AiTeamUi? = null) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).windowInsetsPadding(WindowInsets.statusBars)) {
        val hgt = (LocalConfiguration.current.screenHeightDp * 0.62f).dp
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = hgt)
            .background(AI_PANEL, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
            .clickable(enabled = false) {}  // opaque to touches too: nothing under the sheet reacts
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp).testTag("ai-sheet")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AiAssistantButton(32.dp, null)  // the reference video's header: the assistant's black square, white robot
                Text("AI Assistant", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
                Spacer(Modifier.weight(1f))
                Text("Model", color = AI_TEAL, fontSize = 13.sp, modifier = Modifier.heightIn(min = 48.dp).clickable { onModel() }.padding(horizontal = 10.dp, vertical = 14.dp))
                Text("✕", color = Color.White, fontSize = 18.sp, modifier = Modifier.heightIn(min = 48.dp).width(48.dp).clickable { onClose() }.padding(14.dp))
            }
            Text(model.text, color = if (model.error) AI_RED else if (model.ready) AI_TEAL else AI_GREY, fontSize = 12.sp, modifier = Modifier.testTag("ai-model-line"))
            if (model.askFileAccess) Text("Allow file access (to read the model from Download)", color = AI_TEAL, fontSize = 13.sp,
                modifier = Modifier.heightIn(min = 48.dp).clickable { onFileAccess() }.padding(vertical = 14.dp))
            if (chat.status.isNotEmpty()) Text(chat.status, color = AI_GREY, fontSize = 11.sp)
            if (team != null) AiTeamBar(chat, team)
            // the live task list stays in view (pinned) while the team works; the chat's own card shows it when it is over
            if (team != null) chat.team?.takeIf { it.running }?.let { Box(Modifier.padding(vertical = 4.dp).heightIn(max = 250.dp).verticalScroll(rememberScrollState())) { AiTeamCard(it, chat.tick, team) } }
            if (team != null && chat.skillsOpen) AiSkillsPanel(chat, team)
            val list = rememberLazyListState()
            // the end of the last message in view, also after the keyboard opens (the list gets shorter; emulator run 47021578750)
            val imeBottom = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)
            LaunchedEffect(chat.msgs.size, chat.tick, imeBottom) { if (chat.msgs.isNotEmpty()) list.animateScrollToItem(chat.msgs.size - 1, 100_000) }
            LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 60.dp).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(chat.msgs) { m -> AiBubble(m, chat.tick, onCancel, team) }
            }
            // attachments: chips with an x, before Send
            if (chat.attachments.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (a in chat.attachments.toList()) Row(Modifier.heightIn(min = 40.dp).background(AI_BAR, RoundedCornerShape(10.dp)).padding(start = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (a.thumb != null) Image(a.thumb, null, Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                    else Icon(painterResource(R.drawable.ic_ai_file), null, Modifier.size(20.dp), tint = AI_CYAN)
                    Text(a.name, color = Color.White, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 6.dp).widthIn(max = 160.dp))
                    Text("✕", color = AI_GREY, fontSize = 14.sp, modifier = Modifier.size(40.dp).clickable { chat.attachments.remove(a) }.padding(12.dp))
                }
            }
            Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                AiInputBar(chat, model.ready, model.genie, onSend) { chat.plusOpen = !chat.plusOpen }
            }
            if (!model.ready) Text(if (model.genie) "The NPU model is loading by itself; Send turns on when it is ready" else "Send is available when the model is ready", color = AI_GREY, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
        // the "+" menu, above the bar on the right (the Claude app's)
        if (chat.plusOpen) Column(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 74.dp).width(200.dp)
            .shadow(8.dp, RoundedCornerShape(16.dp)).background(Color(0xFF262A33), RoundedCornerShape(16.dp)).padding(vertical = 6.dp).testTag("ai-plus-menu")) {
            for ((key, label, icon) in listOf(Triple("camera", "Camera", R.drawable.ic_ai_camera), Triple("photos", "Photos", R.drawable.ic_ai_photo),
                    Triple("files", "Files", R.drawable.ic_ai_file))) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { chat.plusOpen = false; onPick(key) }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Icon(painterResource(icon), label, Modifier.size(22.dp), tint = Color.White)
                }
            }
        }
    }
}

/** One rounded bar: Send (↑, round, grey and disabled while the box is empty or the model not ready) on the left, the
 *  text box in the middle (right-to-left text follows the text), "+" on the right. */
@Composable
private fun AiInputBar(chat: AiChat, ready: Boolean, genie: Boolean, onSend: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(AI_BAR, RoundedCornerShape(28.dp)).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val can = AiSendRule.canSend(ready, genie, chat.busy, chat.input, chat.attachments.isNotEmpty())
        Box(Modifier.size(44.dp).background(if (can) Color(0xFFF0F0F0) else Color(0xFF3A4452), CircleShape).clickable(enabled = can) { onSend() }.testTag("ai-send"),
            contentAlignment = Alignment.Center) {
            Text("↑", color = if (can) Color(0xFF1E2430) else Color(0xFF7D8796), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
        LaunchedEffect(chat.focusTick) { if (chat.focusTick > 0) { focus.requestFocus(); keyboard?.show() } }
        // the chat closes (X, or the agents start): the keyboard goes too, or the editor stays squeezed above it
        DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
        Box(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)) {
            if (chat.input.isEmpty()) Text("Type a message", color = AI_GREY, fontSize = 16.sp)
            BasicTextField(chat.input, { chat.input = it }, Modifier.fillMaxWidth().focusRequester(focus).testTag("ai-input"), maxLines = 5,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp, textDirection = TextDirection.Content), cursorBrush = SolidColor(AI_CYAN))
        }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable { onPlus() }.testTag("ai-plus"), contentAlignment = Alignment.Center) {
            Text("+", color = Color.White, fontSize = 26.sp)
        }
    }
}

@Composable
private fun AiBubble(m: AiChat.Msg, tick: Int, onCancel: (AiAgents.Agent) -> Unit, team: AiTeamUi? = null) {
    val rtl = TextStyle(textDirection = TextDirection.Content)
    when (m) {
        is AiChat.Msg.User -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(m.text, color = Color.White, fontSize = 14.sp, style = rtl, modifier = Modifier.widthIn(max = 300.dp)
                .background(AI_USER, RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp)).padding(10.dp))
        }
        is AiChat.Msg.Bot -> Text(m.text, color = Color.White, fontSize = 14.sp, style = rtl, modifier = Modifier.widthIn(max = 320.dp)
            .background(AI_BOT, RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp)).padding(10.dp))
        is AiChat.Msg.Picture -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Image(m.image, m.name, Modifier.size(120.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
        }
        is AiChat.Msg.Agents -> Column(Modifier.background(AI_BOT, RoundedCornerShape(14.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(m.head, color = Color.White, fontSize = 14.sp, style = rtl)
            for (a in m.agents) AiAgentChip(a, tick, onCancel)
            Text("Long-press an agent to cancel it", color = AI_GREY, fontSize = 11.sp)
        }
        is AiChat.Msg.Team -> if (m.team.running) Text(if (m.team.ar) "قايمة المهام فوق، بتتحدث لايف" else "Task list pinned above, live", color = AI_GREY, fontSize = 11.sp, style = rtl)
            else AiTeamCard(m.team, tick, null)
        is AiChat.Msg.Status -> Text(m.text, color = Color.White, fontSize = 13.sp, style = rtl, modifier = Modifier.widthIn(max = 330.dp)
            .border(1.dp, AI_TEAL, RoundedCornerShape(14.dp)).background(Color(0xFF203038), RoundedCornerShape(14.dp)).padding(10.dp).testTag("ai-team-status"))
        is AiChat.Msg.Lines -> Column(Modifier.background(AI_BOT, RoundedCornerShape(14.dp)).padding(10.dp)) {
            for (l in m.lines) Text(l, color = if (l.startsWith("✓")) AI_CYAN else if (l.startsWith("✗")) AI_RED else Color.White, fontSize = 13.sp,
                style = rtl, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}

/** The agents on the model: from the assistant's button each flies to its target ([project]: model point -> dp, or null),
 *  with its label, progress and a tick when done; a strip at the bottom shows them all. [fab]: the button's centre, dp.
 *  Every marker and label stays fully on screen; the strip leaves room for the button (owner 2026-12-03). */
@Composable
fun AiAgentsOverlay(chat: AiChat, fab: Offset, project: (DoubleArray) -> DoubleArray?, frame: Int, onCancel: (AiAgents.Agent) -> Unit) {
    val agents = chat.agents
    if (agents.isEmpty()) return
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) { AiAgentsLayer(chat, fab, project, frame, onCancel) }
}

@Composable
private fun BoxScope.AiAgentsLayer(chat: AiChat, fab: Offset, project: (DoubleArray) -> DoubleArray?, frame: Int, onCancel: (AiAgents.Agent) -> Unit) {
    val agents = chat.agents
    @Suppress("UNUSED_VARIABLE") val t = chat.tick + frame
    val fly = remember(chat.splitAt) { Animatable(0f) }
    LaunchedEffect(chat.splitAt) { fly.snapTo(0f); fly.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }
    val sw = LocalConfiguration.current.screenWidthDp.toFloat()
    for (a in agents) {
        // owner's phone 2026-12-08: a failed agent's red marker stayed on the body; once the run is over it goes
        if (!chat.busy && (a.state == AiAgents.State.FAILED || a.state == AiAgents.State.CANCELLED)) continue
        val c = a.box?.let { b -> project(DoubleArray(3) { (b[it] + b[3 + it]) / 2 }) }
        // a region / body off screen or unknown: the agents line up above the strip
        val goal = if (c != null && c[0] in 0.0..2000.0 && c[1] in 0.0..4000.0) Offset(c[0].toFloat(), c[1].toFloat())
            else Offset(60f + 80f * (a.n - 1), fab.y - 150f)
        val k = (fly.value * agents.size - (a.n - 1) * 0.25f).coerceIn(0f, 1f).let { if (fly.value >= 1f) 1f else it }
        val p0 = Offset(fab.x + (goal.x - fab.x) * k, fab.y + (goal.y - fab.y) * k)
        // on screen, and never on the assistant's button (a marker clamped to the right edge sat on it, run 47023940099)
        val px = p0.x.coerceIn(30f, sw - 30f)
        val p = Offset(px, p0.y.coerceIn(90f, fab.y - (if (kotlin.math.abs(px - fab.x) < 64f) 76f else 40f)))
        Box(Modifier.offset(p.x.dp - 22.dp, p.y.dp - 22.dp).size(44.dp)) {
            AiAgentMarker(44.dp, if (a.state == AiAgents.State.CANCELLED || a.state == AiAgents.State.FAILED) AI_RED else AI_CYAN)
            if (a.state == AiAgents.State.THINKING || a.state == AiAgents.State.WORKING) Canvas(Modifier.fillMaxSize()) {
                drawArc(AI_CYAN, -90f, (360 * a.progress).toFloat().coerceAtLeast(20f), false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
                    topLeft = Offset(-4.dp.toPx(), -4.dp.toPx()), size = Size(size.width + 8.dp.toPx(), size.height + 8.dp.toPx()))
            }
            val m = mark(a.state)
            if (m.isNotEmpty() && finished(a)) Box(Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).size(18.dp)
                .background(stateColor(a), CircleShape), contentAlignment = Alignment.Center) { Text(m, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
        if (k >= 1f) {
            // the label pill under the marker, kept whole on screen (estimated width: about 6.3 dp a character)
            val w = (a.label.length * 6.3f + 16f).coerceAtMost(sw - 16f)
            val lx = (p.x - w / 2).coerceIn(8f, sw - w - 8f)
            Text(a.label, color = Color.White, fontSize = 11.sp, maxLines = 1, modifier = Modifier.offset(lx.dp, p.y.dp + 26.dp).widthIn(max = w.dp)
                .background(Color(0xE617202B), RoundedCornerShape(8.dp)).border(1.dp, AI_CYAN, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
    // the strip: every agent with its progress; the right end leaves room for the assistant's button
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 8.dp, end = 76.dp, bottom = 132.dp)
        .background(Color(0xE617202B), RoundedCornerShape(12.dp)).padding(8.dp)) {
        val working = agents.count { !finished(it) }
        Text(if (working > 0) "$working of ${agents.size} agents working at the same time" else "${agents.size} agents finished",
            color = AI_GREY, fontSize = 11.sp)
        // two chips per row, each half the strip: every chip whole on screen (the guide run 47023955261 cut the third one)
        for (row in agents.chunked(2)) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (a in row) AiAgentChip(a, chat.tick, onCancel, compact = true, modifier = Modifier.weight(1f))
            if (row.size == 1 && agents.size > 2) Spacer(Modifier.weight(1f))
        }
    }
}

/** The assistant's button at [fab] (its centre, dp). */
@Composable
fun AiFabAt(fab: Offset, onClick: () -> Unit) {
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
        Box(Modifier.offset(fab.x.dp - 26.dp, fab.y.dp - 26.dp)) { AiAssistantButton(52.dp, onClick) }
    }
}

// ---- AI team (owner 2026-12-06, docs/ai/IN-APP-AGENTS.md): Team button, task list card, saved skills ----

/** What the team's controls do (the Editor runs them). */
interface AiTeamUi {
    fun toggleTeam()
    fun control(c: AiTeamPlan.Control)
    fun openSkills()
    fun runSkill(s: AiTeamSkill)
    fun exportSkill(s: AiTeamSkill)
    fun deleteSkill(s: AiTeamSkill)
    fun importSkill()
}

/** A chip of at least 48 dp. */
@Composable
private fun AiChip(label: String, on: Boolean, tag: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable { onClick() }.padding(vertical = 6.dp).testTag(tag), contentAlignment = Alignment.Center) {
        Text(label, color = if (on) Color(0xFF10181C) else Color.White, fontSize = 13.sp,
            modifier = Modifier.background(if (on) AI_TEAL else AI_BAR, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 9.dp))
    }
}

@Composable
private fun AiTeamBar(chat: AiChat, ui: AiTeamUi) {
    val ar = chat.msgs.lastOrNull { it is AiChat.Msg.User }?.let { AiChat.arabic((it as AiChat.Msg.User).text) } ?: false
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        AiChip(if (ar) (if (chat.teamMode) "الفريق: شغال" else "الفريق: مقفول") else (if (chat.teamMode) "Team: on" else "Team: off"), chat.teamMode, "ai-team-toggle") { ui.toggleTeam() }
        AiChip((if (ar) "الـ Skills" else "Skills") + if (chat.skills.isEmpty()) "" else " (${chat.skills.size})", chat.skillsOpen, "ai-skills-toggle") { ui.openSkills() }
    }
}

@Composable
private fun AiSkillsPanel(chat: AiChat, ui: AiTeamUi) {
    Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).background(AI_BOT, RoundedCornerShape(14.dp)).padding(10.dp).testTag("ai-skills")) {
        if (chat.skills.isEmpty()) Text("No saved skills yet. After a team run say: \"save this as skill <name>\" / \"احفظ الخطوات دي باسم ...\"",
            color = AI_GREY, fontSize = 12.sp, style = TextStyle(textDirection = TextDirection.Content))
        for (s in chat.skills) Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Text(s.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = TextStyle(textDirection = TextDirection.Content))
            Text("${s.steps.size} steps" + (if (s.params.isEmpty()) "" else " · " + s.params.entries.joinToString { "${it.key}=${it.value}" }) +
                (if (s.description.isEmpty()) "" else " · ${s.description}"), color = AI_GREY, fontSize = 11.sp, maxLines = 2,
                style = TextStyle(textDirection = TextDirection.Content))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AiChip("Run", false, "ai-skill-run") { ui.runSkill(s) }
                AiChip("Export", false, "ai-skill-export") { ui.exportSkill(s) }
                AiChip("Delete", false, "ai-skill-delete") { ui.deleteSkill(s) }
            }
        }
        AiChip("Import a skill file…", false, "ai-skill-import") { ui.importSkill() }
    }
}

/** The team's task list: one row per step (mark, title, try k of n, the reviewer's word), Pause / Resume, Cancel and the
 *  status interval while it runs. [tick] recomposes it on every change. */
@Composable
private fun AiTeamCard(t: AiTeam, tick: Int, ui: AiTeamUi?) {
    val rtl = TextStyle(textDirection = TextDirection.Content)
    val ar = t.ar
    // the team's fields are plain (written by its thread): the card is made again on every tick (an unused parameter is not
    // compared by Compose, so the card stayed "planning" on run 47683669713)
    androidx.compose.runtime.key(tick) { Column(Modifier.widthIn(max = 340.dp).background(AI_BOT, RoundedCornerShape(14.dp)).padding(10.dp).testTag("ai-team-card"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val done = t.steps.count { it.state == AiTeam.StepState.DONE }
        val head = when (t.state) {
            AiTeam.RunState.PLANNING -> if (ar) "الفريق بيخطط…" else "The team is planning…"
            AiTeam.RunState.RUNNING -> if (ar) "الفريق شغال · $done من ${t.steps.size}" else "Team at work · $done of ${t.steps.size}"
            AiTeam.RunState.PAUSED -> if (ar) "متوقف مؤقتاً · $done من ${t.steps.size}" else "Paused · $done of ${t.steps.size}"
            AiTeam.RunState.WAITING_USER -> if (ar) "مستنيك · $done من ${t.steps.size}" else "Waiting for you · $done of ${t.steps.size}"
            AiTeam.RunState.DONE -> if (ar) "خلص · $done من ${t.steps.size}" else "Done · $done of ${t.steps.size}"
            AiTeam.RunState.CANCELLED -> if (ar) "اتلغى · $done من ${t.steps.size}" else "Cancelled · $done of ${t.steps.size}"
        }
        Text(head, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = rtl)
        Text(if (ar) "العامل · المراجع · أنا (المنسق)" else "worker · reviewer · me (liaison)", color = AI_GREY, fontSize = 11.sp, style = rtl)
        for (s in t.steps) {
            val col = when (s.state) { AiTeam.StepState.DONE -> AI_CYAN; AiTeam.StepState.FAILED -> AI_RED; AiTeam.StepState.RUNNING, AiTeam.StepState.CHECKING -> Color.White; else -> AI_GREY }
            Row(verticalAlignment = Alignment.Top) {
                Text(AiChatMark.of(s.state), color = col, fontSize = 15.sp, modifier = Modifier.width(22.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text("${s.n}. ${s.step.title}" + (if (s.tries > 0) "  (${if (ar) "محاولة" else "try"} ${s.tries}/${t.tries})" else "") +
                        (if (s.state == AiTeam.StepState.CHECKING) (if (ar) " · بيتراجع" else " · checking") else ""), color = col, fontSize = 13.sp, style = rtl)
                    if (s.check.isNotEmpty()) Text(s.check, color = if (s.state == AiTeam.StepState.DONE) AI_GREY else AI_RED, fontSize = 11.sp, style = rtl, maxLines = 3)
                }
            }
        }
        if (ui != null && t.running) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (t.state == AiTeam.RunState.PAUSED) AiChip(if (ar) "كمل" else "Resume", true, "ai-team-resume") { ui.control(AiTeamPlan.Control.Resume) }
            else if (t.state == AiTeam.RunState.RUNNING) AiChip(if (ar) "إيقاف مؤقت" else "Pause", false, "ai-team-pause") { ui.control(AiTeamPlan.Control.Pause) }
            if (t.state == AiTeam.RunState.WAITING_USER) {
                AiChip(if (ar) "حاول تاني" else "Retry", true, "ai-team-retry") { ui.control(AiTeamPlan.Control.Retry) }
                AiChip(if (ar) "نط" else "Skip", false, "ai-team-skip") { ui.control(AiTeamPlan.Control.Skip) }
            }
            AiChip(if (ar) "إلغاء" else "Cancel", false, "ai-team-cancel") { ui.control(AiTeamPlan.Control.Cancel) }
            val every = t.timer.everyMin
            AiChip(if (every == 0) (if (ar) "تقارير: مقفولة" else "Reports: off") else if (ar) "تقرير كل $every د" else "Every $every min", false, "ai-team-interval") {
                val next = listOf(5, 10, 20, 30, 0).let { l -> l[(l.indexOf(every).takeIf { it >= 0 } ?: 1) .let { (it + 1) % l.size }] }
                ui.control(AiTeamPlan.Control.Interval(next))
            }
            AiChip(if (ar) "فين وصلنا" else "Status", false, "ai-team-status-now") { ui.control(AiTeamPlan.Control.Status) }
        }
    } }
}
