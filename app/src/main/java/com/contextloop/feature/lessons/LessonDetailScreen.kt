package com.contextloop.feature.lessons

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.contextloop.core.model.Sentence
import com.contextloop.core.model.VocabularyItem
import com.contextloop.ui.components.PersianText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonDetailScreen(
    state: LessonDetailUiState,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddVocab: (String, String) -> Unit,
    onImportBulk: (String) -> Unit,
    onUpdateVocab: (VocabularyItem, String, String) -> Unit,
    onDeleteVocab: (String) -> Unit,
    onMoveVocab: (Int, Int) -> Unit,
    onAddManualSentence: (VocabularyItem, String, String) -> Unit,
    onDeleteSentence: (String) -> Unit,
    onGenerateForItem: (VocabularyItem) -> Unit,
    onGenerateMissing: () -> Unit,
    onResetProgress: () -> Unit,
    onConsumeSnack: () -> Unit
) {
    val snackHost = remember { SnackbarHostState() }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<VocabularyItem?>(null) }
    var manualSentenceTarget by remember { mutableStateOf<VocabularyItem?>(null) }

    LaunchedEffect(state.snackMessage) {
        val msg = state.snackMessage ?: return@LaunchedEffect
        snackHost.showSnackbar(msg)
        onConsumeSnack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.lesson?.name ?: "Lesson", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onResetProgress, enabled = state.sentences.isNotEmpty()) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reset progress")
                    }
                    IconButton(onClick = onPlay, enabled = state.sentences.isNotEmpty()) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play lesson")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackHost) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "Add word")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.isGenerating) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    state.generationProgressText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { showImportDialog = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Bulk Import")
                }
                Button(
                    onClick = { if (state.aiConfigured) onGenerateMissing() else onOpenSettings() },
                    enabled = !state.isGenerating,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (state.aiConfigured) "AI Generate" else "Setup AI")
                }
            }

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Words (${state.vocabulary.size})") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Sentences (${state.sentences.size})") }
                )
            }

            if (selectedTab == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.vocabulary.isEmpty()) {
                        item {
                            Text(
                                "Tap + to add a word or expression, or use Bulk Import to paste a list.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        }
                    }
                    itemsIndexed(state.vocabulary, key = { _, item -> item.id }) { idx, item ->
                        val sentenceCount = state.sentences.count { it.vocabularyId == item.id }
                        val unusedCount = state.sentences.count { it.vocabularyId == item.id && it.shownCount == 0 }
                        VocabRowCard(
                            item = item,
                            sentenceCount = sentenceCount,
                            unusedCount = unusedCount,
                            canMoveUp = idx > 0,
                            canMoveDown = idx < state.vocabulary.lastIndex,
                            onMoveUp = { onMoveVocab(idx, idx - 1) },
                            onMoveDown = { onMoveVocab(idx, idx + 1) },
                            onEdit = { editTarget = item },
                            onDelete = { onDeleteVocab(item.id) },
                            onAddSentence = { manualSentenceTarget = item },
                            onGenerate = { onGenerateForItem(item) }
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.sentences.isEmpty()) {
                        item {
                            Text(
                                "No sentences yet. Generate sentences with AI or add them manually from a word card.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        }
                    }
                    items(state.sentences, key = { it.id }) { sentence ->
                        SentenceBrowserCard(
                            sentence = sentence,
                            onDelete = { onDeleteSentence(sentence.id) }
                        )
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }

    if (showAddDialog) {
        VocabDialog(
            title = "Add Word or Phrase",
            initialTerm = "",
            initialMeaning = "",
            onDismiss = { showAddDialog = false },
            onConfirm = { term, meaning ->
                showAddDialog = false
                onAddVocab(term, meaning)
            }
        )
    }

    editTarget?.let { target ->
        VocabDialog(
            title = "Edit Vocabulary",
            initialTerm = target.term,
            initialMeaning = target.optionalMeaning,
            onDismiss = { editTarget = null },
            onConfirm = { term, meaning ->
                onUpdateVocab(target, term, meaning)
                editTarget = null
            }
        )
    }

    if (showImportDialog) {
        var raw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Bulk Import Vocabulary") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "One item per line (or comma-separated). Optional meaning after colon, e.g. \"GAME: بازی\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = raw,
                        onValueChange = { raw = it },
                        minLines = 5,
                        maxLines = 10,
                        placeholder = { Text("GAME\nRUN: دویدن\nBREAK\nREMARKABLE") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportBulk(raw)
                        showImportDialog = false
                    },
                    enabled = raw.isNotBlank()
                ) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }

    manualSentenceTarget?.let { vocab ->
        var en by remember { mutableStateOf("") }
        var fa by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { manualSentenceTarget = null },
            title = { Text("Add Sentence for \"${vocab.term}\"") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = en,
                        onValueChange = { en = it },
                        label = { Text("English sentence") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = fa,
                        onValueChange = { fa = it },
                        label = { Text("Persian translation (optional)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddManualSentence(vocab, en, fa)
                        manualSentenceTarget = null
                    },
                    enabled = en.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { manualSentenceTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun VocabRowCard(
    item: VocabularyItem,
    sentenceCount: Int,
    unusedCount: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAddSentence: () -> Unit,
    onGenerate: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        item.term,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (item.optionalMeaning.isNotBlank()) {
                        PersianText(
                            text = item.optionalMeaning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "$sentenceCount sentences • $unusedCount unused",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(Icons.Rounded.ArrowUpward, "Move up", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(Icons.Rounded.ArrowDownward, "Move down", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, "Edit", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onAddSentence,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Add Sentence", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onGenerate,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Generate AI", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun SentenceBrowserCard(
    sentence: Sentence,
    onDelete: () -> Unit
) {
    var revealed by remember(sentence.id) { mutableStateOf(false) }

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { revealed = !revealed }
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        sentence.targetTerm,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    "${sentence.usageCategory} • ${sentence.difficulty.label} • Played ${sentence.shownCount}x",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { revealed = !revealed }, modifier = Modifier.size(32.dp)) {
                    Icon(
                        if (revealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = "Toggle translation",
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Delete sentence",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(sentence.englishText, style = MaterialTheme.typography.bodyMedium)
            if (revealed && sentence.persianTranslation.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                PersianText(
                    text = sentence.persianTranslation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun VocabDialog(
    title: String,
    initialTerm: String,
    initialMeaning: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var term by remember { mutableStateOf(initialTerm) }
    var meaning by remember { mutableStateOf(initialMeaning) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = term,
                    onValueChange = { term = it },
                    label = { Text("English word or expression") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = meaning,
                    onValueChange = { meaning = it },
                    label = { Text("Persian hint (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(term, meaning) },
                enabled = term.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
