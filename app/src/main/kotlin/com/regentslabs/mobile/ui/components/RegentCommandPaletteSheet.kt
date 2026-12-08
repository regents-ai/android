package com.regentslabs.mobile.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.regentslabs.mobile.core.model.RegentCommandPaletteMatcher
import com.regentslabs.mobile.ui.features.help.RegentSheetToolbar
import com.regentslabs.mobile.ui.theme.LocalRegentChapter
import com.regentslabs.mobile.ui.theme.RegentColors
import com.regentslabs.mobile.ui.theme.RegentDimens
import com.regentslabs.mobile.ui.theme.RegentType

data class CommandPaletteAction(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: String,
    val icon: ImageVector,
    val onSelect: () -> Unit,
)

/**
 * Fuzzy-filtered Regents Command Palette mirroring iOS's fast launcher sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegentCommandPaletteSheet(
    actions: List<CommandPaletteAction>,
    onOpenHelp: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val chapter = LocalRegentChapter.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, actions) {
        val candidates = actions.map { action ->
            RegentCommandPaletteMatcher.Candidate(
                id = action.id,
                title = action.title,
                keywords = listOf(action.subtitle, action.category),
            )
        }
        val rankedIds = RegentCommandPaletteMatcher.rank(candidates, query)
        val byId = actions.associateBy { it.id }
        rankedIds.mapNotNull { byId[it] }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = RegentColors.Surface,
        scrimColor = RegentColors.SheetDim,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = RegentDimens.SheetTopRadius, topEnd = RegentDimens.SheetTopRadius),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            RegentSheetToolbar(
                title = "Quick Actions",
                onDismiss = onDismiss,
                onOpenHelp = onOpenHelp,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 28.dp),
            ) {
                RegentSectionEyebrow(text = "Command Palette", accent = chapter.key)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Jump to wallet, QR scan, Cloak, agents, settings…", style = RegentType.Body, color = RegentColors.TextMuted) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = chapter.key) },
                singleLine = true,
                shape = RoundedCornerShape(RegentDimens.InputRadius),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = chapter.key,
                    unfocusedBorderColor = RegentColors.Border,
                    focusedTextColor = RegentColors.Chrome,
                    unfocusedTextColor = RegentColors.Chrome,
                    cursorColor = chapter.key,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(filtered, key = { it.id }) { action ->
                    RegentCard(
                        containerColor = RegentColors.Bg,
                        onClick = {
                            onDismiss()
                            action.onSelect()
                        },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = action.icon,
                                contentDescription = null,
                                tint = chapter.key,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = action.title, style = RegentType.SemiBold)
                                Text(text = action.subtitle, style = RegentType.Caption)
                            }
                            RegentStatusPill(label = action.category, color = chapter.key)
                        }
                    }
                }
            }
            }
        }
    }
}
