package com.fajralarm.app.ui.ringing.missions

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fajralarm.app.ui.theme.*
import kotlinx.coroutines.delay

const val DEFAULT_TYPING_QUOTE = "I am awake, energized, and ready for today!"

data class TypingMatchStats(
    val correctPrefixLength: Int,
    val firstMismatchIndex: Int?,
    val isComplete: Boolean,
    val progress: Float
)

fun normalizeTypingText(raw: String, trimEnd: Boolean = false): String {
    val normalized = raw
        .replace('\u2019', '\'')
        .replace('\u2018', '\'')
        .replace('\u201C', '"')
        .replace('\u201D', '"')
        .replace(Regex("\\s+"), " ")
        .trimStart()
    return if (trimEnd) normalized.trimEnd() else normalized
}

fun computeTypingMatchStats(target: String, input: String): TypingMatchStats {
    val cleanTarget = normalizeTypingText(target, trimEnd = true).ifEmpty { DEFAULT_TYPING_QUOTE }
    val normalizedInput = normalizeTypingText(input, trimEnd = false)
    val trimmedInput = normalizeTypingText(input, trimEnd = true)

    var correctPrefix = 0
    var firstMismatch: Int? = null
    val sharedLen = minOf(normalizedInput.length, cleanTarget.length)

    for (i in 0 until sharedLen) {
        if (normalizedInput[i].equals(cleanTarget[i], ignoreCase = true)) {
            if (firstMismatch == null) correctPrefix++
        } else if (firstMismatch == null) {
            firstMismatch = i
        }
    }

    if (firstMismatch == null && normalizedInput.length > cleanTarget.length) {
        firstMismatch = cleanTarget.length
    }

    val isComplete = trimmedInput.isNotEmpty() && trimmedInput.equals(cleanTarget, ignoreCase = true)
    val progress = (correctPrefix.toFloat() / cleanTarget.length.toFloat()).coerceIn(0f, 1f)

    return TypingMatchStats(
        correctPrefixLength = correctPrefix,
        firstMismatchIndex = firstMismatch,
        isComplete = isComplete,
        progress = progress
    )
}

@Composable
fun TypingMissionView(
    targetQuote: String,
    onSuccess: () -> Unit,
    onUserInteraction: () -> Unit = {}
) {
    val currentOnSuccess by rememberUpdatedState(onSuccess)
    val currentOnUserInteraction by rememberUpdatedState(onUserInteraction)
    var userText by remember { mutableStateOf("") }
    var pasteWarning by remember { mutableStateOf(false) }
    var hasCompleted by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    val cleanTarget = remember(targetQuote) {
        normalizeTypingText(targetQuote, trimEnd = true).ifEmpty { DEFAULT_TYPING_QUOTE }
    }
    val normalizedInput = remember(userText) {
        normalizeTypingText(userText, trimEnd = false)
    }
    val stats = remember(cleanTarget, userText) {
        computeTypingMatchStats(cleanTarget, userText)
    }

    val animatedProgress by animateFloatAsState(targetValue = stats.progress, label = "typingProg")

    LaunchedEffect(Unit) {
        delay(150)
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(pasteWarning) {
        if (pasteWarning) {
            delay(2000)
            pasteWarning = false
        }
    }

    LaunchedEffect(stats.isComplete) {
        if (!hasCompleted && stats.isComplete) {
            hasCompleted = true
            currentOnSuccess()
        }
    }

    val highlightedTarget = remember(cleanTarget, normalizedInput) {
        buildAnnotatedString {
            cleanTarget.forEachIndexed { index, ch ->
                when {
                    index < normalizedInput.length -> {
                        if (normalizedInput[index].equals(ch, ignoreCase = true)) {
                            pushStyle(SpanStyle(color = EmeraldGreen, fontWeight = FontWeight.Bold))
                        } else {
                            pushStyle(
                                SpanStyle(
                                    color = TextWhite,
                                    background = DangerRed,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        append(ch)
                        pop()
                    }
                    index == normalizedInput.length -> {
                        pushStyle(
                            SpanStyle(
                                color = TextWhite,
                                fontWeight = FontWeight.Bold,
                                textDecoration = TextDecoration.Underline
                            )
                        )
                        append(ch)
                        pop()
                    }
                    else -> {
                        pushStyle(SpanStyle(color = TextMuted))
                        append(ch)
                        pop()
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Keyboard,
                        contentDescription = null,
                        tint = AlarmyRed,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Typing Mission",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextWhite
                    )
                }
                Text(
                    text = "${stats.correctPrefixLength}/${cleanTarget.length} · ${(animatedProgress * 100).toInt()}%",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (stats.isComplete) EmeraldGreen else AlarmyRed
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            GlowingGradientProgressBar(
                progress = animatedProgress,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Target Phrase Card with live per-character highlight
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .alarmyCard(shape = RoundedCornerShape(16.dp)),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "TYPE THE PHRASE BELOW",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = highlightedTarget,
                    fontSize = 20.sp,
                    lineHeight = 30.sp
                )
            }
        }

        // Input Field (anti-paste + auto-focus + clear button)
        OutlinedTextField(
            value = userText,
            onValueChange = { newValue ->
                if (newValue.length - userText.length > 4) {
                    pasteWarning = true
                    return@OutlinedTextField
                }
                pasteWarning = false
                currentOnUserInteraction()
                userText = if (newValue.length <= cleanTarget.length + 10) newValue else userText
            },
            placeholder = { Text("Start typing here...", color = TextMuted) },
            trailingIcon = {
                if (userText.isNotEmpty()) {
                    IconButton(onClick = {
                        currentOnUserInteraction()
                        userText = ""
                        pasteWarning = false
                    }) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Clear",
                            tint = TextSecondary
                        )
                    }
                }
            },
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                capitalization = KeyboardCapitalization.None,
                imeAction = ImeAction.Done
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextWhite,
                unfocusedTextColor = TextWhite,
                focusedBorderColor = when {
                    stats.firstMismatchIndex != null -> DangerRed
                    stats.isComplete -> EmeraldGreen
                    else -> AlarmyRed
                },
                unfocusedBorderColor = when {
                    stats.firstMismatchIndex != null -> DangerRed
                    stats.isComplete -> EmeraldGreen
                    else -> AlarmyDivider
                },
                focusedContainerColor = AlarmyCard,
                unfocusedContainerColor = AlarmyCard
            ),
            shape = RoundedCornerShape(14.dp),
            minLines = 2,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
        )

        // Compact live feedback line
        Text(
            text = when {
                pasteWarning -> "Pasting is disabled — type each character"
                stats.firstMismatchIndex != null -> "Typo at character ${stats.firstMismatchIndex + 1} — check highlighted letter"
                else -> "Type the phrase above to dismiss the alarm"
            },
            fontSize = 12.sp,
            fontWeight = if (pasteWarning || stats.firstMismatchIndex != null) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                pasteWarning -> AmberWarning
                stats.firstMismatchIndex != null -> DangerRed
                else -> TextMuted
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
