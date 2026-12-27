package com.fajralarm.app.ui.screens

import android.media.MediaPlayer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fajralarm.app.data.AlarmRepository
import com.fajralarm.app.data.CustomSoundItem
import com.fajralarm.app.data.SoundCatalog
import com.fajralarm.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SoundDisplayRow(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val isCustom: Boolean,
    val customId: String? = null
)

@Composable
fun SoundPickerSheet(
    currentSound: String,
    onSoundSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val repository = remember(context) { AlarmRepository(context) }
    val coroutineScope = rememberCoroutineScope()

    var customSounds by remember { mutableStateOf(repository.getCustomSounds()) }
    var selectedSound by remember { mutableStateOf(SoundCatalog.sanitizeSoundId(currentSound)) }
    var selectedCategory by remember { mutableStateOf("All") }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var currentlyPlayingId by remember { mutableStateOf<String?>(null) }
    var isImporting by remember { mutableStateOf(false) }

    fun stopPreview() {
        previewPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
        previewPlayer = null
        currentlyPlayingId = null
    }

    fun togglePreview(soundId: String) {
        if (currentlyPlayingId == soundId) {
            stopPreview()
            return
        }
        stopPreview()
        val player = SoundCatalog.createPreparedMediaPlayer(
            context = context,
            soundId = soundId,
            repository = repository,
            useAlarmUsage = false,
            isLooping = true
        )
        if (player != null) {
            runCatching {
                player.start()
                previewPlayer = player
                currentlyPlayingId = soundId
            }.onFailure {
                runCatching { player.release() }
            }
        } else {
            Toast.makeText(context, "Unable to play this sound", Toast.LENGTH_SHORT).show()
        }
    }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isImporting = true
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                SoundCatalog.importCustomSound(context, uri, repository)
            }
            isImporting = false
            result.onSuccess { item: CustomSoundItem ->
                customSounds = repository.getCustomSounds()
                val newId = SoundCatalog.toCustomSoundId(item.id)
                selectedSound = newId
                selectedCategory = "All"
                togglePreview(newId)
                Toast.makeText(context, "Added \"${item.displayName}\"", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: "Failed to import audio file",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopPreview()
        }
    }

    val allRows = remember(customSounds, selectedCategory) {
        val customRows = customSounds.map {
            SoundDisplayRow(
                id = SoundCatalog.toCustomSoundId(it.id),
                displayName = it.displayName,
                subtitle = "Custom sound",
                isCustom = true,
                customId = it.id
            )
        }
        val builtInRows = SoundCatalog.builtInSounds.map {
            SoundDisplayRow(
                id = it.resName,
                displayName = it.displayName,
                subtitle = it.category,
                isCustom = false
            )
        }
        when (selectedCategory) {
            "My Sounds" -> customRows
            "All" -> customRows + builtInRows
            else -> builtInRows.filter { it.subtitle == selectedCategory }
        }
    }

    fun dismissSheet() {
        stopPreview()
        onDismiss()
    }

    val categories = listOf("All", "My Sounds", "Loud", "Classic", "Nature")

    Dialog(
        onDismissRequest = { dismissSheet() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = AlarmyBackground,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.88f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                // Header: Close | Sound | Done
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { dismissSheet() }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = TextWhite
                        )
                    }
                    Text(
                        text = "Sound",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextWhite
                    )
                    Button(
                        onClick = {
                            stopPreview()
                            onSoundSelected(selectedSound)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AlarmyRed),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text("Done", color = TextWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Prominent "+ Add custom ringtone" card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AlarmyCard,
                    border = BorderStroke(1.dp, AlarmyRed.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !isImporting) {
                            audioPickerLauncher.launch(arrayOf("audio/*"))
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(AlarmyRedSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isImporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = AlarmyRed
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "Add ringtone",
                                    tint = AlarmyRed,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isImporting) "Importing audio..." else "Add custom ringtone",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextWhite
                            )
                            Text(
                                text = "Choose MP3, M4A, WAV, or OGG from device",
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Category Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { category ->
                        val isSelected = selectedCategory == category
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedCategory = category },
                            label = {
                                Text(
                                    text = category,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AlarmyRed,
                                selectedLabelColor = TextWhite,
                                containerColor = AlarmyCard,
                                labelColor = TextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = AlarmyDivider,
                                selectedBorderColor = AlarmyRed
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Sound List
                if (allRows.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "No custom ringtones yet",
                                fontSize = 14.sp,
                                color = TextSecondary
                            )
                            Text(
                                text = "Tap \"Add custom ringtone\" above to import one.",
                                fontSize = 12.sp,
                                color = TextMuted
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(allRows, key = { it.id }) { item ->
                            val isSelected = selectedSound == item.id
                            val isPlaying = currentlyPlayingId == item.id

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) AlarmySurfaceElevated else AlarmyCard,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = when {
                                        isPlaying || isSelected -> AlarmyRed
                                        else -> Color(0xFF262936)
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(62.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        selectedSound = item.id
                                        togglePreview(item.id)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = {
                                            selectedSound = item.id
                                            togglePreview(item.id)
                                        },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = AlarmyRed,
                                            unselectedColor = TextMuted
                                        ),
                                        modifier = Modifier.size(24.dp)
                                    )

                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 12.dp),
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = item.displayName,
                                            fontSize = 14.sp,
                                            fontWeight = if (isSelected || isPlaying) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isPlaying) AlarmyRed else TextWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.subtitle,
                                            fontSize = 11.sp,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (item.isCustom && item.customId != null) {
                                        IconButton(
                                            onClick = {
                                                if (currentlyPlayingId == item.id) stopPreview()
                                                SoundCatalog.deleteCustomSound(context, item.customId, repository)
                                                customSounds = repository.getCustomSounds()
                                                if (selectedSound == item.id) {
                                                    selectedSound = SoundCatalog.DEFAULT_SOUND_ID
                                                }
                                                Toast.makeText(context, "Deleted \"${item.displayName}\"", Toast.LENGTH_SHORT).show()
                                            },
                                            modifier = Modifier.size(34.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DeleteOutline,
                                                contentDescription = "Delete custom sound",
                                                tint = TextMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }

                                    if (isPlaying) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(AlarmyRed)
                                                .clickable { togglePreview(item.id) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Stop,
                                                contentDescription = "Stop",
                                                tint = TextWhite,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(AlarmySurfaceElevated)
                                                .clickable {
                                                    selectedSound = item.id
                                                    togglePreview(item.id)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = "Preview",
                                                tint = TextWhite,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
