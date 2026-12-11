package org.navgurukul.raga.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.navgurukul.raga.BuildConfig
import org.navgurukul.raga.ui.theme.Panel
import org.navgurukul.raga.ui.theme.TextMuted

/**
 * Feedback goes through the listener's own email app: they see the whole message and tap Send themselves,
 * nothing is uploaded by the app and no API key ships in the APK. (Same pattern as Kagaz and Word Power.)
 * The inbox is shared with Word Power and Grammar Power; kagaz/feedback-relay posts each email to Slack,
 * telling the apps apart by the subject "Raga Clock feedback: <kind>", so keep that prefix.
 */
object Feedback {
    const val ADDRESS = "navgurukul-apps-feedback@agentmail.to"
    val kinds = listOf("Problem", "Idea", "Wrong info", "Praise", "Other")

    fun deviceLine(): String =
        "Raga Clock ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}"

    fun subject(kind: String) = "Raga Clock feedback: $kind"

    fun body(message: String, includeDevice: Boolean): String = buildString {
        append(message.trim())
        if (includeDevice) append("\n\n—\n").append(deviceLine())
    }

    /** Opens the email app with everything filled in. Returns false if the phone has no email app. */
    fun send(ctx: Context, kind: String, message: String, includeDevice: Boolean): Boolean {
        val subject = subject(kind)
        val body = body(message, includeDevice)
        // Some mail apps read the mailto: query, others the extras, so set both.
        val uri = Uri.parse("mailto:$ADDRESS?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}")
        val intent = Intent(Intent.ACTION_SENDTO, uri)
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
        return try {
            ctx.startActivity(Intent.createChooser(intent, "Send feedback with"))
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedbackDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var kind by rememberSaveable { mutableStateOf(Feedback.kinds.first()) }
    var message by rememberSaveable { mutableStateOf("") }
    var includeDevice by rememberSaveable { mutableStateOf(true) }
    var noMailApp by rememberSaveable { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Panel,
            modifier = Modifier.fillMaxWidth().padding(16.dp).imePadding(),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Send feedback", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "A song in the wrong prahar, a recording that won't play, or an idea? " +
                        "Tell the Navgurukul team that builds Raga Clock. We read every message.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Feedback.kinds.forEach { k ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k) })
                    }
                }
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                    placeholder = {
                        Text(
                            when (kind) {
                                "Problem" -> "What happened, and what did you expect?"
                                "Idea" -> "What would make Raga Clock better for you?"
                                "Wrong info" -> "Which raga or recording? What is wrong about it?"
                                "Praise" -> "What do you enjoy about Raga Clock?"
                                else -> "Write in any language"
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Row(
                    Modifier.fillMaxWidth().clickable { includeDevice = !includeDevice },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(includeDevice, { includeDevice = it })
                    Column(Modifier.weight(1f)) {
                        Text("Include app and phone details", style = MaterialTheme.typography.bodyLarge)
                        Text(Feedback.deviceLine(), style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    }
                }
                Text(
                    "This opens your email app with the message ready. Nothing is sent until you tap Send there. " +
                        "We see your email address so we can reply.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                if (noMailApp) {
                    Text(
                        "No email app found. Write to ${Feedback.ADDRESS}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(
                        onClick = {
                            noMailApp = !Feedback.send(ctx, kind, message, includeDevice)
                            if (!noMailApp) onDismiss()
                        },
                        enabled = message.isNotBlank(),
                    ) { Text("Write email") }
                }
            }
        }
    }
}
