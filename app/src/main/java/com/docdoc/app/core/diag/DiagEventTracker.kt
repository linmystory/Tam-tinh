package com.docdoc.app

import android.content.Context

/**
 * Bộ ghi nhận sự kiện ứng dụng chuẩn hóa (thay thế www/diag.js).
 * Gọi trực tiếp DiagLogger, không qua cầu nối JS.
 */
object DiagEventTracker {
    fun event(ctx: Context?, area: String, detail: String) {
        DiagLogger.logApp(ctx, "[$area] $detail")
    }

    fun error(ctx: Context?, area: String, err: Throwable) {
        val msg = err.message ?: err.javaClass.simpleName
        DiagLogger.logApp(ctx, "[$area][ERR] $msg")
        DiagLogger.logCaught(area, err)
    }

    fun network(ctx: Context?, url: String, status: Int, protocol: String = "", elapsedMs: Long = -1L) {
        val extra = buildString {
            if (protocol.isNotBlank()) append(" ($protocol)")
            if (elapsedMs >= 0L) append(" ${elapsedMs}ms")
        }
        DiagLogger.logApp(ctx, "[net] $url -> HTTP $status$extra")
    }

    fun formatSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
