package com.docdoc.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Bộ Vector Icon chuẩn Material 3 (24×24dp, đơn sắc, đồng nhất độ dày nét) cho Tam Tinh Native.
 * - Không phụ thuộc thư viện material-icons-extended (siêu nhẹ, không tăng dung lượng APK).
 * - Mọi icon trang trí khi dùng trong NavigationBarItem / DropdownMenuItem đều đặt
 *   contentDescription = null để TalkBack chỉ đọc gọn đúng tên mục tiếng Việt.
 * - 4 tab chính có đủ 2 trạng thái Outlined (chưa chọn) và Filled (đang chọn).
 */
object AppIcons {
    private val ink = SolidColor(Color.Black)

    private fun strokeVector(
        name: String,
        strokeWidth: Float = 1.9f,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = null,
            stroke = ink,
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }.build()

    private fun fillVector(
        name: String,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = ink,
            stroke = null,
            pathBuilder = block
        )
    }.build()

    val NewsOutlined: ImageVector by lazy {
        strokeVector("NewsOutlined") {
            // Khung tờ báo
            moveTo(4f, 5f); lineTo(18f, 5f); lineTo(18f, 19f); lineTo(5f, 19f)
            quadTo(4f, 19f, 4f, 18f); close()
            // Nếp gấp bên phải
            moveTo(18f, 9f); lineTo(20f, 9f); lineTo(20f, 17f)
            quadTo(20f, 19f, 18f, 19f)
            // Tiêu đề & dòng chữ
            moveTo(7.5f, 9f); lineTo(14.5f, 9f)
            moveTo(7.5f, 12.5f); lineTo(14.5f, 12.5f)
            moveTo(7.5f, 16f); lineTo(12f, 16f)
        }
    }

    val NewsFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "NewsFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = ink, pathFillType = PathFillType.EvenOdd) {
                // Thân tờ báo
                moveTo(4f, 4f); lineTo(18f, 4f); quadTo(19f, 4f, 19f, 5f)
                lineTo(19f, 8f); lineTo(20f, 8f); quadTo(21f, 8f, 21f, 9f)
                lineTo(21f, 17f); quadTo(21f, 20f, 18f, 20f)
                lineTo(5f, 20f); quadTo(3f, 20f, 3f, 18f)
                lineTo(3f, 5f); quadTo(3f, 4f, 4f, 4f); close()
                // 3 rãnh chữ khoét rỗng (tint-safe trong mọi theme sáng/tối)
                moveTo(6f, 7.6f); lineTo(15.5f, 7.6f); lineTo(15.5f, 9.4f); lineTo(6f, 9.4f); close()
                moveTo(6f, 11.2f); lineTo(15.5f, 11.2f); lineTo(15.5f, 13f); lineTo(6f, 13f); close()
                moveTo(6f, 14.8f); lineTo(12f, 14.8f); lineTo(12f, 16.6f); lineTo(6f, 16.6f); close()
            }
        }.build()
    }

    val BooksOutlined: ImageVector by lazy {
        strokeVector("BooksOutlined") {
            // Sách mở 2 trang
            moveTo(12f, 6.5f); quadTo(8.5f, 4.5f, 3.5f, 5.5f); lineTo(3.5f, 18.5f)
            quadTo(8.5f, 17.5f, 12f, 19.5f); close()
            moveTo(12f, 6.5f); quadTo(15.5f, 4.5f, 20.5f, 5.5f); lineTo(20.5f, 18.5f)
            quadTo(15.5f, 17.5f, 12f, 19.5f); close()
        }
    }

    val BooksFilled: ImageVector by lazy {
        fillVector("BooksFilled") {
            moveTo(11.2f, 6.1f); quadTo(8f, 4.3f, 3.3f, 5.3f); quadTo(2.5f, 5.5f, 2.5f, 6.3f)
            lineTo(2.5f, 18.4f); quadTo(2.5f, 19.3f, 3.5f, 19.2f)
            quadTo(8f, 18.3f, 11.2f, 20f); close()
            moveTo(12.8f, 6.1f); quadTo(16f, 4.3f, 20.7f, 5.3f); quadTo(21.5f, 5.5f, 21.5f, 6.3f)
            lineTo(21.5f, 18.4f); quadTo(21.5f, 19.3f, 20.5f, 19.2f)
            quadTo(16f, 18.3f, 12.8f, 20f); close()
        }
    }

    val TextDocOutlined: ImageVector by lazy {
        strokeVector("TextDocOutlined") {
            moveTo(6f, 3.5f); lineTo(14.5f, 3.5f); lineTo(19f, 8f); lineTo(19f, 20f)
            quadTo(19f, 20.5f, 18.5f, 20.5f); lineTo(6f, 20.5f)
            quadTo(5.5f, 20.5f, 5.5f, 20f); lineTo(5.5f, 4f); quadTo(5.5f, 3.5f, 6f, 3.5f); close()
            moveTo(14f, 3.5f); lineTo(14f, 8.5f); lineTo(19f, 8.5f)
            moveTo(8.5f, 12f); lineTo(16f, 12f)
            moveTo(8.5f, 15.5f); lineTo(16f, 15.5f)
        }
    }

    val TextDocFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "TextDocFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(fill = ink, pathFillType = PathFillType.EvenOdd) {
                moveTo(6f, 3f); lineTo(14.5f, 3f); lineTo(19.5f, 8f); lineTo(19.5f, 20f)
                quadTo(19.5f, 21f, 18.5f, 21f); lineTo(6f, 21f)
                quadTo(5f, 21f, 5f, 20f); lineTo(5f, 4f); quadTo(5f, 3f, 6f, 3f); close()
                // Khoét rãnh dòng chữ
                moveTo(8f, 11.1f); lineTo(16.4f, 11.1f); lineTo(16.4f, 12.9f); lineTo(8f, 12.9f); close()
                moveTo(8f, 14.9f); lineTo(14.4f, 14.9f); lineTo(14.4f, 16.7f); lineTo(8f, 16.7f); close()
            }
        }.build()
    }

    val WebOutlined: ImageVector by lazy {
        strokeVector("WebOutlined") {
            // Quả địa cầu
            moveTo(12f, 3f); arcTo(9f, 9f, 0f, true, true, 11.99f, 3f); close()
            moveTo(3.3f, 12f); lineTo(20.7f, 12f)
            moveTo(12f, 3f); quadTo(16.5f, 12f, 12f, 21f)
            moveTo(12f, 3f); quadTo(7.5f, 12f, 12f, 21f)
        }
    }

    val WebFilled: ImageVector by lazy {
        strokeVector("WebFilled", strokeWidth = 2.4f) {
            // Quả địa cầu nét đậm khi chọn (đơn sắc tint-safe)
            moveTo(12f, 3f); arcTo(9f, 9f, 0f, true, true, 11.99f, 3f); close()
            moveTo(3.3f, 12f); lineTo(20.7f, 12f)
            moveTo(12f, 3f); quadTo(16.5f, 12f, 12f, 21f)
            moveTo(12f, 3f); quadTo(7.5f, 12f, 12f, 21f)
        }
    }

    val RitualsOutlined: ImageVector by lazy {
        strokeVector("RitualsOutlined") {
            // Ngọn lửa / hương trầm tối giản
            moveTo(12f, 3f); quadTo(16.5f, 8f, 16.5f, 13f)
            arcTo(4.5f, 4.5f, 0f, true, true, 7.5f, 13f)
            quadTo(7.5f, 8f, 12f, 3f); close()
            moveTo(8f, 20.5f); lineTo(16f, 20.5f)
        }
    }

    val TuViOutlined: ImageVector by lazy {
        strokeVector("TuViOutlined") {
            // Ngôi sao 4 cánh tinh tú (Tử Vi)
            moveTo(12f, 3f); lineTo(14.3f, 9.7f); lineTo(21f, 12f); lineTo(14.3f, 14.3f)
            lineTo(12f, 21f); lineTo(9.7f, 14.3f); lineTo(3f, 12f); lineTo(9.7f, 9.7f); close()
        }
    }

    val IChingOutlined: ImageVector by lazy {
        strokeVector("IChingOutlined", strokeWidth = 2.2f) {
            // Biểu tượng quẻ Dịch (hào dương / âm cân đối)
            moveTo(4f, 6.5f); lineTo(20f, 6.5f)
            moveTo(4f, 12f); lineTo(10.2f, 12f)
            moveTo(13.8f, 12f); lineTo(20f, 12f)
            moveTo(4f, 17.5f); lineTo(20f, 17.5f)
        }
    }

    val CompassOutlined: ImageVector by lazy {
        strokeVector("CompassOutlined") {
            moveTo(12f, 3f); arcTo(9f, 9f, 0f, true, true, 11.99f, 3f); close()
            moveTo(16.2f, 7.8f); lineTo(13.8f, 13.8f); lineTo(7.8f, 16.2f); lineTo(10.2f, 10.2f); close()
        }
    }

    val SettingsOutlined: ImageVector by lazy {
        strokeVector("SettingsOutlined") {
            moveTo(12f, 9f); arcTo(3f, 3f, 0f, true, true, 11.99f, 9f); close()
            moveTo(12f, 3f); lineTo(12f, 5.5f)
            moveTo(12f, 18.5f); lineTo(12f, 21f)
            moveTo(3f, 12f); lineTo(5.5f, 12f)
            moveTo(18.5f, 12f); lineTo(21f, 12f)
            moveTo(5.6f, 5.6f); lineTo(7.4f, 7.4f)
            moveTo(16.6f, 16.6f); lineTo(18.4f, 18.4f)
            moveTo(18.4f, 5.6f); lineTo(16.6f, 7.4f)
            moveTo(7.4f, 16.6f); lineTo(5.6f, 18.4f)
        }
    }

    val DiagOutlined: ImageVector by lazy {
        strokeVector("DiagOutlined") {
            moveTo(3f, 12f); lineTo(7.5f, 12f); lineTo(10f, 6f); lineTo(14f, 18f)
            lineTo(16.5f, 12f); lineTo(21f, 12f)
        }
    }

    val MoreVert: ImageVector by lazy {
        fillVector("MoreVert") {
            moveTo(12f, 5f); arcTo(1.75f, 1.75f, 0f, true, true, 11.99f, 5f); close()
            moveTo(12f, 10.25f); arcTo(1.75f, 1.75f, 0f, true, true, 11.99f, 10.25f); close()
            moveTo(12f, 15.5f); arcTo(1.75f, 1.75f, 0f, true, true, 11.99f, 15.5f); close()
        }
    }

    val Check: ImageVector by lazy {
        strokeVector("Check") {
            moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f)
        }
    }

    val ArrowDropDown: ImageVector by lazy {
        fillVector("ArrowDropDown") {
            moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f); close()
        }
    }

    val ArrowBack: ImageVector by lazy {
        strokeVector("ArrowBack") {
            moveTo(20f, 12f); lineTo(4f, 12f)
            moveTo(10f, 6f); lineTo(4f, 12f); lineTo(10f, 18f)
        }
    }

    val PlayArrow: ImageVector by lazy {
        fillVector("PlayArrow") {
            moveTo(8f, 5.5f); lineTo(19f, 12f); lineTo(8f, 18.5f); close()
        }
    }

    val PauseBars: ImageVector by lazy {
        fillVector("PauseBars") {
            moveTo(6.5f, 5.5f); lineTo(10.5f, 5.5f); lineTo(10.5f, 18.5f); lineTo(6.5f, 18.5f); close()
            moveTo(13.5f, 5.5f); lineTo(17.5f, 5.5f); lineTo(17.5f, 18.5f); lineTo(13.5f, 18.5f); close()
        }
    }

    val StopSquare: ImageVector by lazy {
        fillVector("StopSquare") {
            moveTo(6.5f, 6.5f); lineTo(17.5f, 6.5f); lineTo(17.5f, 17.5f); lineTo(6.5f, 17.5f); close()
        }
    }

    fun forTab(tab: AppScreen, selected: Boolean): ImageVector = when (tab) {
        AppScreen.NEWS -> if (selected) NewsFilled else NewsOutlined
        AppScreen.BOOKS -> if (selected) BooksFilled else BooksOutlined
        AppScreen.TEXT -> if (selected) TextDocFilled else TextDocOutlined
        else -> if (selected) WebFilled else WebOutlined
    }

    fun forMenu(screen: AppScreen): ImageVector = when (screen) {
        AppScreen.RITUALS -> RitualsOutlined
        AppScreen.TUVI -> TuViOutlined
        AppScreen.ICHING -> IChingOutlined
        AppScreen.COMPASS -> CompassOutlined
        AppScreen.SETTINGS -> SettingsOutlined
        AppScreen.DIAG -> DiagOutlined
        else -> TextDocOutlined
    }
}
