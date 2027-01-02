package com.docdoc.app

import android.content.Context
import android.content.Intent
import android.view.SoundEffectConstants
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

/**
 * Helper dùng chung phát âm thanh chạm gốc của Android (SoundEffectConstants.CLICK)
 * và tôn trọng cài đặt "Âm thanh chạm" / chế độ im lặng của thiết bị.
 */
@Composable
fun rememberClickSound(): () -> Unit {
    val view = LocalView.current
    return remember(view) {
        { view.playSoundEffect(SoundEffectConstants.CLICK) }
    }
}

@Composable
fun ClickButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val clickSound = rememberClickSound()
    Button(
        onClick = {
            clickSound()
            onClick()
        },
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled
    ) {
        Text(text)
    }
}

@Composable
fun ClickOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val clickSound = rememberClickSound()
    OutlinedButton(
        onClick = {
            clickSound()
            onClick()
        },
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled
    ) {
        Text(text)
    }
}

fun sharePlainText(context: Context, title: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(intent, "Chia sẻ").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(chooser)
}
