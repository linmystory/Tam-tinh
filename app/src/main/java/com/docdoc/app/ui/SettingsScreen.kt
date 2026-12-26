package com.docdoc.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    onlineConfig: OnlineTtsConfig,
    ttsManager: TtsEngineManager,
    speechRate: Float,
    onRateChange: (Float) -> Unit,
    speechPitch: Float,
    onPitchChange: (Float) -> Unit,
    keepAwake: Boolean,
    onKeepAwakeChange: (Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val clickSound = rememberClickSound()
    var provider by remember { mutableStateOf(onlineConfig.getProvider().ifBlank { "google" }) }
    var apiKey by remember(provider) { mutableStateOf(onlineConfig.getApiKey(provider)) }
    var region by remember { mutableStateOf(onlineConfig.getAzureRegion()) }
    var status by remember { mutableStateOf("Khóa API được mã hóa AES-256-GCM bằng Android Keystore.") }
    var usage by remember { mutableStateOf(onlineConfig.getUsageChars()) }
    val engines = remember { ttsManager.listEngines() }

    val rateLevels = listOf(
        0.5f to "0.5x - Rất chậm",
        0.6f to "0.6x - Chậm nhiều",
        0.75f to "0.75x - Chậm",
        0.85f to "0.85x - Hơi chậm",
        1.0f to "1.0x - Bình thường",
        1.15f to "1.15x - Hơi nhanh",
        1.25f to "1.25x - Nhanh",
        1.5f to "1.5x - Khá nhanh",
        1.75f to "1.75x - Rất nhanh",
        2.0f to "2.0x - Nhanh nhất"
    )
    val pitchLevels = listOf(
        0.5f to "0.5 - Trầm nhất",
        0.75f to "0.75 - Trầm",
        1.0f to "1.0 - Bình thường",
        1.25f to "1.25 - Cao",
        1.5f to "1.5 - Khá cao",
        1.75f to "1.75 - Cao hơn",
        2.0f to "2.0 - Cao nhất"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Cài đặt", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        // Một nút gạt duy nhất gọn gàng, đưa luôn chú thích vào bên trong (không tách tiêu đề riêng)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    clickSound()
                    onKeepAwakeChange(!keepAwake)
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Giữ màn hình luôn sáng — tắt thì màn hình tự tắt như bình thường",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
                Switch(
                    checked = keepAwake,
                    onCheckedChange = {
                        clickSound()
                        onKeepAwakeChange(it)
                    }
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Bộ đọc trên thiết bị (${engines.size})", fontWeight = FontWeight.SemiBold)
                if (engines.isEmpty()) {
                    Text("Đang khởi tạo hoặc không lấy được danh sách.", style = MaterialTheme.typography.bodySmall)
                } else {
                    engines.forEach { e ->
                        Text("${e.label} (${e.name})", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tốc độ đọc (${String.format("%.2gx", speechRate)})", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rateLevels.forEach { (value, label) ->
                        FilterChip(
                            selected = speechRate == value,
                            onClick = { clickSound(); onRateChange(value) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cao độ giọng nói (${String.format("%.2g", speechPitch)})", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pitchLevels.forEach { (value, label) ->
                        FilterChip(
                            selected = speechPitch == value,
                            onClick = { clickSound(); onPitchChange(value) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Giọng đọc Online (tùy chọn)", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("google" to "Google Cloud", "azure" to "Azure Speech").forEach { (id, label) ->
                        FilterChip(
                            selected = provider == id,
                            onClick = { clickSound(); provider = id },
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Khóa API ($provider)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (provider == "azure") {
                    OutlinedTextField(
                        value = region,
                        onValueChange = { region = it },
                        label = { Text("Vùng Azure (vd: southeastasia)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ClickButton(text = "Lưu cấu hình", onClick = {
                        try {
                            onlineConfig.setProvider(provider)
                            onlineConfig.setApiKey(provider, apiKey)
                            if (provider == "azure") onlineConfig.setAzureRegion(region)
                            status = "Đã lưu mã hóa bằng Android Keystore."
                        } catch (t: Throwable) {
                            status = "Lỗi lưu khóa: ${t.message}"
                        }
                    })
                    ClickOutlinedButton(text = "Kiểm tra giọng", onClick = {
                        status = "Đang tải danh sách giọng..."
                        scope.launch {
                            try {
                                val list = onlineConfig.fetchVoices(provider)
                                status = "Kết nối thành công: ${list.size} giọng tiếng Việt."
                                usage = onlineConfig.getUsageChars()
                            } catch (t: Throwable) {
                                status = "Lỗi: ${t.message}"
                            }
                        }
                    })
                }
                Text("Ký tự đã dùng tháng này: $usage", style = MaterialTheme.typography.bodySmall)
                Text(status, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
