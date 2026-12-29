package com.docdoc.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Nút chọn mở bằng ModalBottomSheet + LazyColumn dùng chung cho mọi tab và Cài đặt:
 * - Khởi tạo trực tiếp initialFirstVisibleItemIndex = selectedIdx để mục đang chọn nằm sát đầu danh sách.
 * - Vẫn vuốt ngược lên các mục trước và vuốt xuôi xuống các mục sau mượt mà.
 * - Đưa focus vào đúng mục đang chọn để TalkBack không nhảy về mục số 1.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> SelectorDropdownButton(
    label: String,
    selectedText: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val clickSound = rememberClickSound()
    var expanded by remember { mutableStateOf(false) }

    val selectedIdx = remember(options, selectedText) {
        options.indexOfFirst { it.second == selectedText }
            .takeIf { it >= 0 }
            ?: options.indexOfFirst { it.second.equals(selectedText, ignoreCase = true) }
    }

    OutlinedButton(
        onClick = {
            clickSound()
            expanded = true
        },
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$label: $selectedText",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = AppIcons.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    if (expanded) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val initialIndex = selectedIdx.coerceAtLeast(0)
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
        val selectedFocusRequester = remember { FocusRequester() }

        LaunchedEffect(initialIndex, options.size) {
            if (options.isNotEmpty()) {
                withFrameNanos { }
                listState.scrollToItem(initialIndex.coerceIn(0, options.lastIndex))
                delay(120)
                runCatching { selectedFocusRequester.requestFocus() }
            }
        }

        ModalBottomSheet(
            onDismissRequest = { expanded = false },
            sheetState = sheetState
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    clickSound()
                    expanded = false
                }) {
                    Text("Đóng")
                }
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .padding(bottom = 16.dp)
            ) {
                itemsIndexed(options) { idx, (value, text) ->
                    val isSelected = idx == selectedIdx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isSelected) {
                                    Modifier.focusRequester(selectedFocusRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .focusable()
                            .semantics {
                                selected = isSelected
                                if (isSelected) {
                                    stateDescription = "Đang chọn"
                                }
                            }
                            .clickable(role = Role.Button) {
                                clickSound()
                                expanded = false
                                onSelect(value)
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = AppIcons.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
