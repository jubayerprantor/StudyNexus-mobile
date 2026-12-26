package com.studynexus.mobile.ui.components

import com.studynexus.mobile.data.userMessage
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lets the same action done several times share one message, and one Undo. */
class MessageGroup(val key: String, val count: Int = 1, val text: (Int) -> String)

class Message(
    val text: String,
    val actionLabel: String? = null,
    val action: (suspend () -> Unit)? = null,
    val group: MessageGroup? = null,
    /** Runs once when the message goes away without its action: timeout, dismissal or a newer one. */
    val onExpire: (() -> Unit)? = null,
    /** A question waits for its turn instead of taking the place of an Undo. */
    val isQuestion: Boolean = false,
    val durationMs: Long = UNDO_MS,
) {
    companion object {
        const val UNDO_MS = 8_000L

        fun undo(text: String, group: MessageGroup? = null, onExpire: (() -> Unit)? = null, undo: suspend () -> Unit) =
            Message(text, "Undo", undo, group, onExpire)
    }
}

/**
 * Owns the one visible message of the app, and deletes that wait for its Undo. Lives as long as the
 * app, so both survive a change of screen. Use on the main thread only.
 */
@Stable
class Messages(val scope: CoroutineScope) {
    var current by mutableStateOf<Message?>(null)
        private set

    /** Items to leave out of lists because they are about to be deleted, such as "session:id". */
    var hiddenKeys by mutableStateOf<Set<String>>(emptySet())
        private set

    private val waiting = ArrayDeque<Message>()
    private var countdown: Job? = null

    /**
     * A message with Undo takes the place of the current one. Any other waits while there is
     * something to answer, and of the plain ones only the newest waits.
     */
    fun show(next: Message) {
        val shown = current
        val group = next.group
        if (shown?.group != null && group != null && shown.group.key == group.key) {
            val count = shown.group.count + group.count
            display(
                Message.undo(
                    text = group.text(count),
                    group = MessageGroup(group.key, count, group.text),
                    onExpire = {
                        shown.onExpire?.invoke()
                        next.onExpire?.invoke()
                    },
                    undo = {
                        next.action?.invoke()
                        shown.action?.invoke()
                    },
                ),
            )
            return
        }
        if ((next.action == null || next.isQuestion) && shown?.action != null) {
            waiting.removeAll { !next.isQuestion && !it.isQuestion }
            waiting.addLast(next)
            return
        }
        display(next)
        shown?.onExpire?.invoke()
    }

    fun showError(error: Throwable, what: String) = show(Message("$what ${error.userMessage()}"))

    fun dismiss(message: Message) {
        if (take(message)) message.onExpire?.invoke()
    }

    fun act(message: Message) {
        if (!take(message)) return
        scope.launch {
            runCatching { message.action?.invoke() }.onFailure { showError(it, "That didn't work.") }
        }
    }

    /** Carries out what is only waiting for its Undo. Called when the app leaves the screen. */
    fun flush() {
        current?.takeIf { it.onExpire != null }?.let(::dismiss)
    }

    /**
     * Hides items and runs [commit] once their Undo is gone.
     *
     * @param title names a single item. Several are counted, as in "Deleted 3 tasks"
     */
    fun deleteLater(
        keys: Set<String>,
        title: String,
        noun: String,
        verb: String = "Deleted",
        commit: suspend () -> Unit,
    ) {
        if (keys.isEmpty() || hiddenKeys.containsAll(keys)) return
        hiddenKeys = hiddenKeys + keys
        val text = { count: Int -> "$verb $count ${noun}s" }
        show(
            Message.undo(
                text = if (keys.size == 1) "$verb \"$title\"" else text(keys.size),
                group = MessageGroup("$verb $noun", keys.size, text),
                onExpire = {
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { commit() } }
                            // The items stay hidden while their lists reload.
                            .onSuccess { delay(RELOAD_MS) }
                            .onFailure { showError(it, "Couldn't delete that.") }
                        hiddenKeys = hiddenKeys - keys
                    }
                },
                undo = { hiddenKeys = hiddenKeys - keys },
            ),
        )
    }

    private fun take(message: Message): Boolean {
        if (current !== message) return false
        display(waiting.removeFirstOrNull())
        return true
    }

    private fun display(next: Message?) {
        countdown?.cancel()
        current = next
        if (next != null) {
            countdown = scope.launch {
                realTimeDelay(next.durationMs)
                dismiss(next)
            }
        }
    }

    private companion object {
        const val RELOAD_MS = 2_000L
    }
}

/** Waits by the real clock. In tests the screen's own clock runs much faster. */
suspend fun realTimeDelay(ms: Long) = withContext(Dispatchers.Default) { delay(ms) }

val LocalMessages = staticCompositionLocalOf<Messages> { error("No messages") }

@Composable
fun MessageHost(messages: Messages, modifier: Modifier = Modifier) {
    val message = messages.current ?: return
    val tokens = LocalStudyNexusTokens.current
    Surface(
        color = tokens.surface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(HairlineBorder, tokens.borderStrong),
        shadowElevation = 6.dp,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message.text,
                color = tokens.textPrimary,
                fontSize = 14.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            message.actionLabel?.let { label ->
                TextButton(onClick = { messages.act(message) }) {
                    Text(label, color = tokens.accent, fontWeight = FontWeight.SemiBold)
                }
            }
            IconButton(onClick = { messages.dismiss(message) }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = "Dismiss message",
                    tint = tokens.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}
