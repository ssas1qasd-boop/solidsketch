package com.solidsketchapp.app.ai

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** AI agents (owner 2026-12-02): the assistant as a chat, and its agents on the model (reference:
 *  docs/reference/ai_agents_reference.mp4). State only; the Editor runs the requests. */
class AiChat {
    sealed class Msg {
        class User(val text: String) : Msg()
        class Bot(val text: String) : Msg()
        /** The assistant's answer to a split: one chip per agent. */
        class Agents(val head: String, val agents: List<AiAgents.Agent>) : Msg()
        /** One line per agent at the end. */
        class Lines(val lines: List<String>) : Msg()
    }

    val msgs = mutableStateListOf<Msg>()
    var open by mutableStateOf(false)
    var input by mutableStateOf("")
    var busy by mutableStateOf(false)
    /** The agents of the request running now (empty: none). */
    var agents by mutableStateOf<List<AiAgents.Agent>>(emptyList())
    /** Goes up on every agent change (recomposes the icons, chips and strip). */
    var tick by mutableIntStateOf(0)
    var splitAt by mutableLongStateOf(0L)
    var status by mutableStateOf("")

    val running get() = agents.any { it.state != AiAgents.State.DONE && it.state != AiAgents.State.FAILED && it.state != AiAgents.State.CANCELLED }
}

val AI_TEAL = Color(0xFF2EC4B6)
private val AI_PANEL = Color(0xF21E2430)
private val AI_USER = Color(0xFF3B6FD8)
private val AI_BOT = Color(0xFF2B3140)
private val AI_RED = Color(0xFFE05555)

/** The assistant's robot (head, eyes, mouth), drawn. */
@Composable
fun AiRobot(modifier: Modifier, color: Color = AI_TEAL, bg: Color = Color(0xFF14313A)) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawRoundRect(bg, cornerRadius = CornerRadius(w * 0.22f))
        drawRoundRect(color, cornerRadius = CornerRadius(w * 0.22f), style = Stroke(w * 0.06f))
        val head = Size(w * 0.56f, h * 0.42f); val tl = Offset(w * 0.22f, h * 0.30f)
        drawRoundRect(color, tl, head, CornerRadius(w * 0.1f), style = Stroke(w * 0.06f))
        drawLine(color, Offset(w * 0.5f, h * 0.30f), Offset(w * 0.5f, h * 0.18f), w * 0.06f, StrokeCap.Round)
        drawCircle(color, w * 0.045f, Offset(w * 0.5f, h * 0.16f))
        drawCircle(color, w * 0.055f, Offset(w * 0.39f, h * 0.47f)); drawCircle(color, w * 0.055f, Offset(w * 0.61f, h * 0.47f))
        drawLine(color, Offset(w * 0.40f, h * 0.60f), Offset(w * 0.60f, h * 0.60f), w * 0.05f, StrokeCap.Round)
    }
}

private fun stateColor(a: AiAgents.Agent) = when (a.state) {
    AiAgents.State.DONE -> AI_TEAL
    AiAgents.State.FAILED, AiAgents.State.CANCELLED -> AI_RED
    else -> Color(0xFF9AA6B8)
}

private fun mark(a: AiAgents.Agent) = when (a.state) {
    AiAgents.State.DONE -> "✓"; AiAgents.State.FAILED -> "!"; AiAgents.State.CANCELLED -> "✕"
    AiAgents.State.THINKING -> "…"; else -> ""
}

/** One agent's chip ("Agent 1 · title"); long press cancels it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AiAgentChip(a: AiAgents.Agent, tick: Int, onCancel: (AiAgents.Agent) -> Unit, compact: Boolean = false) {
    @Suppress("UNUSED_VARIABLE") val t = tick
    Row(Modifier.heightIn(min = 48.dp).background(Color(0xFF17202B), RoundedCornerShape(10.dp)).border(1.dp, stateColor(a), RoundedCornerShape(10.dp))
        .combinedClickable(onClick = {}, onLongClick = { onCancel(a) }).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AiRobot(Modifier.size(24.dp), stateColor(a).takeIf { a.state != AiAgents.State.WAITING || a.steps > 0 } ?: AI_TEAL)
        Column(Modifier.widthIn(max = if (compact) 110.dp else 240.dp)) {
            Text(if (compact) "Agent ${a.n}" else a.label, color = Color.White, fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(progress = { a.progress.toFloat() }, modifier = Modifier.width(if (compact) 72.dp else 120.dp).padding(top = 3.dp),
                color = stateColor(a).takeIf { a.state.ordinal >= AiAgents.State.DONE.ordinal } ?: AI_TEAL, trackColor = Color(0xFF33404F))
        }
        val m = mark(a)
        if (m.isNotEmpty()) Text(m, color = stateColor(a), fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** The chat sheet: bubbles, the agents' chips, a text box with a send button. */
@Composable
fun BoxScope.AiChatSheet(chat: AiChat, ready: Boolean, onSend: () -> Unit, onClose: () -> Unit, onCancel: (AiAgents.Agent) -> Unit, onModel: () -> Unit) {
    val hgt = (LocalConfiguration.current.screenHeightDp * 0.58f).dp
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = hgt).fillMaxHeight(0.58f)
        .background(AI_PANEL, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AiRobot(Modifier.size(28.dp))
            Text("AI Assistant", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
            Spacer(Modifier.weight(1f))
            Text("Model", color = AI_TEAL, fontSize = 13.sp, modifier = Modifier.heightIn(min = 48.dp).clickable { onModel() }.padding(horizontal = 10.dp, vertical = 14.dp))
            Text("✕", color = Color.White, fontSize = 18.sp, modifier = Modifier.heightIn(min = 48.dp).width(48.dp).clickable { onClose() }.padding(14.dp))
        }
        if (chat.status.isNotEmpty()) Text(chat.status, color = Color(0xFF9AA6B8), fontSize = 11.sp)
        val list = rememberLazyListState()
        LaunchedEffect(chat.msgs.size, chat.tick) { if (chat.msgs.isNotEmpty()) list.animateScrollToItem(chat.msgs.size - 1) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chat.msgs) { m ->
                when (m) {
                    is AiChat.Msg.User -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Text(m.text, color = Color.White, fontSize = 14.sp, modifier = Modifier.widthIn(max = 300.dp)
                            .background(AI_USER, RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp)).padding(10.dp))
                    }
                    is AiChat.Msg.Bot -> Text(m.text, color = Color.White, fontSize = 14.sp, modifier = Modifier.widthIn(max = 320.dp)
                        .background(AI_BOT, RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp)).padding(10.dp))
                    is AiChat.Msg.Agents -> Column(Modifier.background(AI_BOT, RoundedCornerShape(14.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(m.head, color = Color.White, fontSize = 14.sp)
                        for (a in m.agents) AiAgentChip(a, chat.tick, onCancel)
                        Text("Long-press an agent to cancel it", color = Color(0xFF9AA6B8), fontSize = 11.sp)
                    }
                    is AiChat.Msg.Lines -> Column(Modifier.background(AI_BOT, RoundedCornerShape(14.dp)).padding(10.dp)) {
                        for (l in m.lines) Text(l, color = if (l.startsWith("✓")) AI_TEAL else if (l.startsWith("✗")) AI_RED else Color.White, fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            OutlinedTextField(chat.input, { chat.input = it }, Modifier.weight(1f), placeholder = { Text("Ask the assistant…") }, maxLines = 4)
            val can = ready && !chat.busy && chat.input.isNotBlank()
            Box(Modifier.padding(start = 8.dp).size(48.dp).background(if (can) AI_TEAL else Color(0xFF3A4452), CircleShape).clickable(enabled = can) { onSend() },
                contentAlignment = Alignment.Center) { Text("↑", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** The assistant's button on the model (bottom right). */
@Composable
fun BoxScope.AiFab(modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.align(Alignment.BottomEnd).size(52.dp).clickable { onClick() }) { AiRobot(Modifier.fillMaxSize()) }
}

/** The agents on the model: from the assistant's button each flies to its target ([project]: model point -> dp, or null),
 *  with its label, progress and a tick when done; a strip at the bottom shows them all. [fab]: the button's centre, dp. */
@Composable
fun BoxScope.AiAgentsLayer(chat: AiChat, fab: Offset, project: (DoubleArray) -> DoubleArray?, frame: Int, onCancel: (AiAgents.Agent) -> Unit) {
    val agents = chat.agents
    if (agents.isEmpty()) return
    @Suppress("UNUSED_VARIABLE") val t = chat.tick + frame
    val fly = remember(chat.splitAt) { Animatable(0f) }
    LaunchedEffect(chat.splitAt) { fly.snapTo(0f); fly.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }
    for (a in agents) {
        val c = a.box?.let { b -> project(DoubleArray(3) { (b[it] + b[3 + it]) / 2 }) }
        // a region / body off screen or unknown: the agents line up above the strip
        val goal = if (c != null && c[0] in 0.0..2000.0 && c[1] in 0.0..4000.0) Offset(c[0].toFloat(), c[1].toFloat())
            else Offset(60f + 80f * (a.n - 1), fab.y - 120f)
        val k = (fly.value * agents.size - (a.n - 1) * 0.25f).coerceIn(0f, 1f).let { if (fly.value >= 1f) 1f else it }
        val sw = LocalConfiguration.current.screenWidthDp.toFloat()
        val p0 = Offset(fab.x + (goal.x - fab.x) * k, fab.y + (goal.y - fab.y) * k)
        val p = Offset(p0.x.coerceIn(72f, sw - 72f), p0.y.coerceIn(90f, fab.y))  // icon and label stay on screen
        Column(Modifier.offset(p.x.dp - 22.dp, p.y.dp - 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(44.dp)) {
                AiRobot(Modifier.fillMaxSize(), stateColor(a).takeIf { a.state.ordinal >= AiAgents.State.DONE.ordinal } ?: AI_TEAL)
                if (a.state == AiAgents.State.THINKING || a.state == AiAgents.State.WORKING) Canvas(Modifier.fillMaxSize()) {
                    drawArc(AI_TEAL, -90f, (360 * a.progress).toFloat().coerceAtLeast(20f), false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
                        topLeft = Offset(-4.dp.toPx(), -4.dp.toPx()), size = Size(size.width + 8.dp.toPx(), size.height + 8.dp.toPx()))
                }
                val m = mark(a)
                if (m.isNotEmpty() && a.state.ordinal >= AiAgents.State.DONE.ordinal) Box(Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).size(18.dp)
                    .background(stateColor(a), CircleShape), contentAlignment = Alignment.Center) { Text(m, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
            if (k >= 1f) Text(a.label, color = Color.White, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp)
                .background(Color(0xCC17202B), RoundedCornerShape(8.dp)).border(1.dp, AI_TEAL, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
    // the strip: every agent with its progress
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 132.dp)
        .background(Color(0xE617202B), RoundedCornerShape(12.dp)).padding(8.dp)) {
        val working = agents.count { it.state.ordinal < AiAgents.State.DONE.ordinal }
        Text(if (working > 0) "$working of ${agents.size} agents working at the same time" else "${agents.size} agents finished",
            color = Color(0xFF9AA6B8), fontSize = 11.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (a in agents) AiAgentChip(a, chat.tick, onCancel, compact = true)
        }
    }
}

/** Full-screen holders for the Editor's Box (the agents, the button, the chat). */
@Composable
fun AiAgentsOverlay(chat: AiChat, fab: Offset, project: (DoubleArray) -> DoubleArray?, frame: Int, onCancel: (AiAgents.Agent) -> Unit) {
    if (chat.agents.isEmpty()) return
    Box(Modifier.fillMaxSize()) { AiAgentsLayer(chat, fab, project, frame, onCancel) }
}

@Composable
fun AiFabAt(fab: Offset, onClick: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.offset(fab.x.dp - 26.dp, fab.y.dp - 26.dp).size(52.dp).clickable { onClick() }) { AiRobot(Modifier.fillMaxSize()) }
    }
}

@Composable
fun AiChatOverlay(chat: AiChat, ready: Boolean, onSend: () -> Unit, onClose: () -> Unit, onCancel: (AiAgents.Agent) -> Unit, onModel: () -> Unit) {
    Box(Modifier.fillMaxSize()) { AiChatSheet(chat, ready, onSend, onClose, onCancel, onModel) }
}
