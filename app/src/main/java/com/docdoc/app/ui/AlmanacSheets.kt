package com.docdoc.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.docdoc.app.GoodDayCandidate
import com.docdoc.app.HiepKyDungSuRule
import com.docdoc.app.LunarCalendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayPickerBottomSheet(
    day: Int,
    month: Int,
    year: Int,
    hourIdx: Int,
    optionalBirthYearText: String,
    dayOptions: List<Pair<Int, String>>,
    monthOptions: List<Pair<Int, String>>,
    viewHourOptions: List<Pair<Int, String>>,
    onDayChange: (Int) -> Unit,
    onMonthChange: (Int) -> Unit,
    onYearChange: (Int) -> Unit,
    onHourChange: (Int) -> Unit,
    onOptionalBirthYearChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val clickSound = rememberClickSound()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var yearText by remember(year) { mutableStateOf(year.toString()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Chọn ngày, giờ & tuổi (tùy chọn)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { clickSound(); onDismiss() }) {
                    Text("Xong")
                }
            }
            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectorDropdownButton(
                    label = "Ngày",
                    selectedText = "$day",
                    options = dayOptions,
                    onSelect = onDayChange,
                    modifier = Modifier.weight(1f)
                )
                SelectorDropdownButton(
                    label = "Tháng",
                    selectedText = "$month",
                    options = monthOptions,
                    onSelect = onMonthChange,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = yearText,
                onValueChange = { raw ->
                    val filtered = raw.filter { it.isDigit() }.take(4)
                    yearText = filtered
                    filtered.toIntOrNull()?.let { y ->
                        if (y in 1900..2100) onYearChange(y)
                    }
                },
                label = { Text("Năm xem dương lịch (1900–2100)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            val hourLabel = if (hourIdx < 0) {
                "Cả ngày (chưa chọn giờ)"
            } else {
                "${LunarCalendar.CHI[hourIdx]} (${LunarCalendar.HOUR_RANGES[hourIdx]})"
            }
            SelectorDropdownButton(
                label = "Giờ xem",
                selectedText = hourLabel,
                options = viewHourOptions,
                onSelect = onHourChange
            )
            OutlinedTextField(
                value = optionalBirthYearText,
                onValueChange = { raw ->
                    onOptionalBirthYearChange(raw.filter { it.isDigit() }.take(4))
                },
                label = { Text("Năm sinh người cần xem (âm lịch, tùy chọn)") },
                placeholder = { Text("Để trống nếu xem chung") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoodDaysBottomSheet(
    rule: HiepKyDungSuRule,
    solarMonth: Int,
    solarYear: Int,
    candidates: List<GoodDayCandidate>,
    onPickDay: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val clickSound = rememberClickSound()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Ngày hợp: ${rule.label}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Tháng $solarMonth/$solarYear · ${candidates.size} ngày phù hợp",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { clickSound(); onDismiss() }) {
                Text("Đóng")
            }
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        if (candidates.isEmpty()) {
            Text(
                text = "Không có ngày nào đạt mức Nên dùng hoặc Cân nhắc cho việc này trong tháng $solarMonth/$solarYear theo dữ liệu hiện có.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(20.dp)
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .padding(bottom = 16.dp)
            ) {
                items(candidates, key = { "${it.solarYear}-${it.solarMonth}-${it.solarDay}" }) { c ->
                    val leap = if (c.info.lunar.leap) " (nhuận)" else ""
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (c.eval.level == "CAT") {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                clickSound()
                                onPickDay(c.solarDay)
                                onDismiss()
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Dương ${c.solarDay}/${c.solarMonth}/${c.solarYear} · Âm ${c.info.lunar.day}/${c.info.lunar.month}$leap — ${c.eval.levelLabel}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Ngày ${c.info.dayCanChi} · Trực ${c.info.trucName} · Điểm ${c.eval.score}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (c.eval.matchedNghi.isNotEmpty()) {
                                Text(
                                    text = "Nên gặp: ${c.eval.matchedNghi.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (c.eval.cheSatNote != null) {
                                Text(
                                    text = c.eval.cheSatNote,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (c.eval.ageRelationLine != null) {
                                Text(
                                    text = c.eval.ageRelationLine,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
