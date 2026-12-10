package com.hongguo.android

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 全应用统一的圆润矢量图标库（24×24 视框，圆头圆角描边 + 饱满圆角实心变体）。
 * 视觉语言对齐沉浸暗场右侧栏与 iOS SF Symbols 风格，供手机端与 TV 端共享。
 */
internal object AppIcons {
    private const val VIEWPORT = 24f
    private const val STROKE = 1.72f
    private val InkBrush = SolidColor(Color.Black)

    // ==================== 导航与核心主图标 ====================

    val Home: ImageVector by lazy {
        icon("Home") {
            strokePath {
                roundedPolygon(
                    listOf(
                        12f to 3.3f,
                        20.2f to 9.8f,
                        20.2f to 19.8f,
                        3.8f to 19.8f,
                        3.8f to 9.8f,
                    ),
                    cornerRadius = { i -> if (i == 0) 2.2f else if (i == 1 || i == 4) 1.8f else 2.5f },
                )
            }
            strokePath {
                moveTo(9.4f, 19.8f)
                lineTo(9.4f, 15.2f)
                arcTo(2.6f, 2.6f, 0f, false, true, 14.6f, 15.2f)
                lineTo(14.6f, 19.8f)
            }
        }
    }

    val HomeFilled: ImageVector by lazy {
        icon("HomeFilled") {
            fillPath(evenOdd = true) {
                roundedPolygon(
                    listOf(
                        12f to 2.8f,
                        20.8f to 9.7f,
                        20.8f to 20.4f,
                        3.2f to 20.4f,
                        3.2f to 9.7f,
                    ),
                    cornerRadius = { i -> if (i == 0) 2.6f else if (i == 1 || i == 4) 2.0f else 3.0f },
                )
                roundRect(9.5f, 14.4f, 14.5f, 20.5f, 2.2f)
            }
        }
    }

    val LiveTv: ImageVector by lazy {
        icon("LiveTv") {
            strokePath {
                roundRect(3.2f, 7.2f, 20.8f, 19.8f, 3.3f)
                moveTo(8.5f, 3.6f)
                lineTo(12f, 7.1f)
                lineTo(15.5f, 3.6f)
            }
            fillPath {
                roundedPolygon(
                    listOf(10.2f to 10.8f, 15.3f to 13.5f, 10.2f to 16.2f),
                    cornerRadius = { 0.85f },
                )
            }
        }
    }

    val LiveTvFilled: ImageVector by lazy {
        icon("LiveTvFilled") {
            strokePath(width = 1.85f) {
                moveTo(8.5f, 3.6f)
                lineTo(12f, 7.0f)
                lineTo(15.5f, 3.6f)
            }
            fillPath(evenOdd = true) {
                roundRect(2.6f, 6.8f, 21.4f, 20.3f, 3.7f)
                roundedPolygon(
                    listOf(10.0f to 10.4f, 15.8f to 13.55f, 10.0f to 16.7f),
                    cornerRadius = { 0.9f },
                )
            }
        }
    }

    val Explore: ImageVector by lazy {
        icon("Explore") {
            strokePath { circle(12f, 12f, 8.9f) }
            strokePath {
                roundedPolygon(
                    listOf(15.6f to 8.4f, 13.7f to 13.7f, 8.4f to 15.6f, 10.3f to 10.3f),
                    cornerRadius = { 0.75f },
                )
            }
        }
    }

    val ExploreFilled: ImageVector by lazy {
        icon("ExploreFilled") {
            fillPath(evenOdd = true) {
                circle(12f, 12f, 9.5f)
                roundedPolygon(
                    listOf(16.0f to 8.0f, 13.9f to 13.9f, 8.0f to 16.0f, 10.1f to 10.1f),
                    cornerRadius = { 0.85f },
                )
            }
        }
    }

    val VideoLibrary: ImageVector by lazy {
        icon("VideoLibrary") {
            strokePath {
                roundRect(6.2f, 3.5f, 20.5f, 17.8f, 3.1f)
                moveTo(3.5f, 8.2f)
                lineTo(3.5f, 17.6f)
                arcTo(3.1f, 3.1f, 0f, false, false, 6.6f, 20.7f)
                lineTo(16.0f, 20.7f)
            }
            fillPath {
                roundedPolygon(
                    listOf(11.3f to 8.1f, 16.2f to 10.65f, 11.3f to 13.2f),
                    cornerRadius = { 0.8f },
                )
            }
        }
    }

    val VideoLibraryFilled: ImageVector by lazy {
        icon("VideoLibraryFilled") {
            strokePath(width = 1.85f) {
                moveTo(3.5f, 8.2f)
                lineTo(3.5f, 17.6f)
                arcTo(3.1f, 3.1f, 0f, false, false, 6.6f, 20.7f)
                lineTo(16.0f, 20.7f)
            }
            fillPath(evenOdd = true) {
                roundRect(5.8f, 3.1f, 20.9f, 18.2f, 3.4f)
                roundedPolygon(
                    listOf(11.1f to 7.8f, 16.6f to 10.65f, 11.1f to 13.5f),
                    cornerRadius = { 0.85f },
                )
            }
        }
    }

    val Star: ImageVector by lazy {
        icon("Star") {
            strokePath { roundedStar(cx = 12f, cy = 12.45f, outerR = 9.35f, innerR = 4.68f) }
        }
    }

    val StarFilled: ImageVector by lazy {
        icon("StarFilled") {
            fillPath { roundedStar(cx = 12f, cy = 12.45f, outerR = 9.85f, innerR = 4.95f) }
        }
    }

    val Person: ImageVector by lazy {
        icon("Person") {
            strokePath {
                circle(12f, 7.8f, 3.7f)
                moveTo(4.7f, 19.6f)
                curveTo(4.7f, 15.8f, 7.9f, 13.8f, 12f, 13.8f)
                curveTo(16.1f, 13.8f, 19.3f, 15.8f, 19.3f, 19.6f)
            }
        }
    }

    val PersonFilled: ImageVector by lazy {
        icon("PersonFilled") {
            fillPath {
                circle(12f, 7.6f, 4.1f)
                moveTo(4.4f, 19.1f)
                curveTo(4.4f, 15.4f, 7.8f, 13.5f, 12f, 13.5f)
                curveTo(16.2f, 13.5f, 19.6f, 15.4f, 19.6f, 19.1f)
                curveTo(19.6f, 20.1f, 18.8f, 20.8f, 17.7f, 20.8f)
                lineTo(6.3f, 20.8f)
                curveTo(5.2f, 20.8f, 4.4f, 20.1f, 4.4f, 19.1f)
                close()
            }
        }
    }

    val Grid: ImageVector by lazy {
        icon("Grid") {
            val pad = 3.5f
            val gap = 2.6f
            val cell = (VIEWPORT - pad * 2f - gap) / 2f
            val r = cell * 0.32f
            strokePath {
                for (row in 0..1) {
                    for (col in 0..1) {
                        val left = pad + col * (cell + gap)
                        val top = pad + row * (cell + gap)
                        roundRect(left, top, left + cell, top + cell, r)
                    }
                }
            }
        }
    }

    val Info: ImageVector by lazy {
        icon("Info") {
            strokePath {
                circle(12f, 12f, 8.85f)
                moveTo(12f, 11.65f)
                lineTo(12f, 16.1f)
            }
            fillPath { circle(12f, 8.45f, 1.12f) }
        }
    }

    // ==================== 播放与媒体控制 ====================

    val Play: ImageVector by lazy {
        icon("Play") {
            strokePath {
                roundedPolygon(
                    listOf(7.2f to 5.2f, 18.8f to 12f, 7.2f to 18.8f),
                    cornerRadius = { 1.85f },
                )
            }
        }
    }

    val PlayFilled: ImageVector by lazy {
        icon("PlayFilled") {
            fillPath {
                roundedPolygon(
                    listOf(6.8f to 4.8f, 19.2f to 12f, 6.8f to 19.2f),
                    cornerRadius = { 2.0f },
                )
            }
        }
    }

    val PlayCircle: ImageVector by lazy {
        icon("PlayCircle") {
            strokePath { circle(12f, 12f, 8.9f) }
            fillPath {
                roundedPolygon(
                    listOf(10.0f to 8.6f, 16.0f to 12f, 10.0f to 15.4f),
                    cornerRadius = { 0.95f },
                )
            }
        }
    }

    val Pause: ImageVector by lazy {
        icon("Pause") {
            fillPath {
                roundRect(6.4f, 5.2f, 10.2f, 18.8f, 1.9f)
                roundRect(13.8f, 5.2f, 17.6f, 18.8f, 1.9f)
            }
        }
    }

    val SkipNext: ImageVector by lazy {
        icon("SkipNext") {
            fillPath {
                roundedPolygon(
                    listOf(5.6f to 6.0f, 14.8f to 12f, 5.6f to 18.0f),
                    cornerRadius = { 1.45f },
                )
                roundRect(16.1f, 6.0f, 18.5f, 18.0f, 1.2f)
            }
        }
    }

    val FastForward: ImageVector by lazy {
        icon("FastForward") {
            fillPath {
                roundedPolygon(
                    listOf(3.8f to 6.9f, 11.4f to 12f, 3.8f to 17.1f),
                    cornerRadius = { 1.15f },
                )
                roundedPolygon(
                    listOf(12.6f to 6.9f, 20.2f to 12f, 12.6f to 17.1f),
                    cornerRadius = { 1.15f },
                )
            }
        }
    }

    val PictureInPicture: ImageVector by lazy {
        icon("PictureInPicture") {
            strokePath { roundRect(2.8f, 4.7f, 21.2f, 19.3f, 3.1f) }
            fillPath { roundRect(11.6f, 11.5f, 18.6f, 16.7f, 1.55f) }
        }
    }

    val FullscreenExit: ImageVector by lazy {
        icon("FullscreenExit") {
            strokePath(width = 1.9f) {
                moveTo(4.2f, 9.2f); lineTo(7.4f, 9.2f); quadTo(9.2f, 9.2f, 9.2f, 7.4f); lineTo(9.2f, 4.2f)
                moveTo(19.8f, 9.2f); lineTo(16.6f, 9.2f); quadTo(14.8f, 9.2f, 14.8f, 7.4f); lineTo(14.8f, 4.2f)
                moveTo(4.2f, 14.8f); lineTo(7.4f, 14.8f); quadTo(9.2f, 14.8f, 9.2f, 16.6f); lineTo(9.2f, 19.8f)
                moveTo(19.8f, 14.8f); lineTo(16.6f, 14.8f); quadTo(14.8f, 14.8f, 14.8f, 16.6f); lineTo(14.8f, 19.8f)
            }
        }
    }

    val ScreenRotation: ImageVector by lazy {
        icon("ScreenRotation") {
            strokePath {
                roundedPolygon(
                    listOf(10.5f to 5.6f, 18.4f to 13.5f, 13.5f to 18.4f, 5.6f to 10.5f),
                    cornerRadius = { 1.6f },
                )
                moveTo(15.2f, 3.8f)
                arcTo(8.8f, 8.8f, 0f, false, true, 20.4f, 10.0f)
                moveTo(20.7f, 7.3f); lineTo(20.5f, 10.2f); lineTo(17.7f, 9.4f)
                moveTo(8.8f, 20.2f)
                arcTo(8.8f, 8.8f, 0f, false, true, 3.6f, 14.0f)
                moveTo(3.3f, 16.7f); lineTo(3.5f, 13.8f); lineTo(6.3f, 14.6f)
            }
        }
    }

    val Lock: ImageVector by lazy {
        icon("Lock") {
            strokePath {
                roundRect(5.2f, 10.6f, 18.8f, 20.2f, 3.0f)
                moveTo(8.2f, 10.6f)
                lineTo(8.2f, 7.8f)
                arcTo(3.8f, 3.8f, 0f, false, true, 15.8f, 7.8f)
                lineTo(15.8f, 10.6f)
            }
            fillPath { circle(12f, 15.4f, 1.35f) }
        }
    }

    val LockOpen: ImageVector by lazy {
        icon("LockOpen") {
            strokePath {
                roundRect(5.2f, 10.6f, 18.8f, 20.2f, 3.0f)
                moveTo(8.2f, 10.6f)
                lineTo(8.2f, 7.6f)
                arcTo(3.8f, 3.8f, 0f, false, true, 15.5f, 6.2f)
            }
            fillPath { circle(12f, 15.4f, 1.35f) }
        }
    }

    val Brightness: ImageVector by lazy {
        icon("Brightness") {
            strokePath {
                circle(12f, 12f, 4.1f)
                for (i in 0 until 8) {
                    val rad = Math.toRadians(i * 45.0)
                    val dx = cos(rad).toFloat()
                    val dy = sin(rad).toFloat()
                    moveTo(12f + dx * 6.9f, 12f + dy * 6.9f)
                    lineTo(12f + dx * 9.0f, 12f + dy * 9.0f)
                }
            }
        }
    }

    val VolumeUp: ImageVector by lazy {
        icon("VolumeUp") {
            strokePath {
                roundedPolygon(
                    listOf(
                        4.0f to 9.3f,
                        7.6f to 9.3f,
                        12.4f to 5.4f,
                        12.4f to 18.6f,
                        7.6f to 14.7f,
                        4.0f to 14.7f,
                    ),
                    cornerRadius = { 0.85f },
                )
                moveTo(15.6f, 9.2f)
                arcTo(4.0f, 4.0f, 0f, false, true, 15.6f, 14.8f)
                moveTo(18.2f, 6.7f)
                arcTo(7.3f, 7.3f, 0f, false, true, 18.2f, 17.3f)
            }
        }
    }

    val VolumeDown: ImageVector by lazy {
        icon("VolumeDown") {
            strokePath {
                roundedPolygon(
                    listOf(
                        4.0f to 9.3f,
                        7.6f to 9.3f,
                        12.4f to 5.4f,
                        12.4f to 18.6f,
                        7.6f to 14.7f,
                        4.0f to 14.7f,
                    ),
                    cornerRadius = { 0.85f },
                )
                moveTo(15.8f, 9.2f)
                arcTo(4.0f, 4.0f, 0f, false, true, 15.8f, 14.8f)
            }
        }
    }

    val VolumeOff: ImageVector by lazy {
        icon("VolumeOff") {
            strokePath {
                roundedPolygon(
                    listOf(
                        4.0f to 9.3f,
                        7.6f to 9.3f,
                        12.4f to 5.4f,
                        12.4f to 18.6f,
                        7.6f to 14.7f,
                        4.0f to 14.7f,
                    ),
                    cornerRadius = { 0.85f },
                )
                moveTo(15.7f, 9.4f); lineTo(20.1f, 14.6f)
                moveTo(20.1f, 9.4f); lineTo(15.7f, 14.6f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        icon("Bolt") {
            fillPath {
                roundedPolygon(
                    listOf(
                        13.6f to 2.6f,
                        5.8f to 13.0f,
                        11.3f to 13.0f,
                        10.2f to 21.4f,
                        18.2f to 10.9f,
                        12.7f to 10.9f,
                    ),
                    cornerRadius = { 0.7f },
                )
            }
        }
    }

    val Movie: ImageVector by lazy {
        icon("Movie") {
            strokePath {
                roundRect(3.2f, 4.8f, 20.8f, 19.2f, 3.1f)
                moveTo(3.4f, 9.5f); lineTo(20.6f, 9.5f)
                moveTo(8.4f, 5.0f); lineTo(6.8f, 9.4f)
                moveTo(13.2f, 5.0f); lineTo(11.6f, 9.4f)
                moveTo(18.0f, 5.0f); lineTo(16.4f, 9.4f)
            }
        }
    }

    // ==================== 方向与基础操作 ====================

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight", autoMirror = true) {
            strokePath(width = 1.9f) {
                moveTo(9.4f, 6.4f)
                lineTo(14.3f, 11.3f)
                quadTo(15.0f, 12f, 14.3f, 12.7f)
                lineTo(9.4f, 17.6f)
            }
        }
    }

    val ChevronLeft: ImageVector by lazy {
        icon("ChevronLeft", autoMirror = true) {
            strokePath(width = 1.9f) {
                moveTo(14.6f, 6.4f)
                lineTo(9.7f, 11.3f)
                quadTo(9.0f, 12f, 9.7f, 12.7f)
                lineTo(14.6f, 17.6f)
            }
        }
    }

    val ExpandMore: ImageVector by lazy {
        icon("ExpandMore") {
            strokePath(width = 1.9f) {
                moveTo(6.4f, 9.4f)
                lineTo(11.3f, 14.3f)
                quadTo(12f, 15.0f, 12.7f, 14.3f)
                lineTo(17.6f, 9.4f)
            }
        }
    }

    val ExpandLess: ImageVector by lazy {
        icon("ExpandLess") {
            strokePath(width = 1.9f) {
                moveTo(6.4f, 14.6f)
                lineTo(11.3f, 9.7f)
                quadTo(12f, 9.0f, 12.7f, 9.7f)
                lineTo(17.6f, 14.6f)
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        icon("ArrowBack", autoMirror = true) {
            strokePath(width = 1.9f) {
                moveTo(19.0f, 12f)
                lineTo(5.6f, 12f)
                moveTo(11.0f, 6.5f)
                lineTo(6.1f, 11.4f)
                quadTo(5.4f, 12f, 6.1f, 12.6f)
                lineTo(11.0f, 17.5f)
            }
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            strokePath(width = 1.9f) {
                moveTo(6.6f, 6.6f); lineTo(17.4f, 17.4f)
                moveTo(17.4f, 6.6f); lineTo(6.6f, 17.4f)
            }
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            strokePath(width = 2.05f) {
                moveTo(5.2f, 12.5f)
                lineTo(9.4f, 16.7f)
                quadTo(10.0f, 17.3f, 10.6f, 16.7f)
                lineTo(18.8f, 7.6f)
            }
        }
    }

    val CheckCircle: ImageVector by lazy {
        icon("CheckCircle") {
            strokePath {
                circle(12f, 12f, 8.9f)
                moveTo(8.3f, 12.2f)
                lineTo(10.7f, 14.6f)
                quadTo(11.1f, 15.0f, 11.5f, 14.6f)
                lineTo(15.9f, 9.6f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh") {
            strokePath(width = 1.85f) {
                moveTo(19.6f, 12.4f)
                arcTo(7.7f, 7.7f, 0f, true, true, 17.5f, 6.6f)
                lineTo(19.5f, 8.4f)
                moveTo(19.7f, 4.4f)
                lineTo(19.7f, 8.5f)
                lineTo(15.6f, 8.5f)
            }
        }
    }

    val Search: ImageVector by lazy {
        icon("Search") {
            strokePath(width = 1.85f) {
                circle(10.8f, 10.8f, 6.6f)
                moveTo(15.7f, 15.7f)
                lineTo(20.0f, 20.0f)
            }
        }
    }

    val Tune: ImageVector by lazy {
        icon("Tune") {
            strokePath {
                moveTo(3.8f, 6.6f); lineTo(7.0f, 6.6f)
                moveTo(11.6f, 6.6f); lineTo(20.2f, 6.6f)
                circle(9.3f, 6.6f, 2.2f)

                moveTo(3.8f, 12f); lineTo(12.6f, 12f)
                moveTo(17.2f, 12f); lineTo(20.2f, 12f)
                circle(14.9f, 12f, 2.2f)

                moveTo(3.8f, 17.4f); lineTo(8.2f, 17.4f)
                moveTo(12.8f, 17.4f); lineTo(20.2f, 17.4f)
                circle(10.5f, 17.4f, 2.2f)
            }
        }
    }

    val SwapVert: ImageVector by lazy {
        icon("SwapVert") {
            strokePath(width = 1.85f) {
                moveTo(8.4f, 18.6f); lineTo(8.4f, 5.6f)
                moveTo(5.2f, 8.8f); lineTo(8.4f, 5.6f); lineTo(11.6f, 8.8f)
                moveTo(15.6f, 5.4f); lineTo(15.6f, 18.4f)
                moveTo(12.4f, 15.2f); lineTo(15.6f, 18.4f); lineTo(18.8f, 15.2f)
            }
        }
    }

    val SwapHoriz: ImageVector by lazy {
        icon("SwapHoriz") {
            strokePath(width = 1.85f) {
                moveTo(5.4f, 8.4f); lineTo(18.4f, 8.4f)
                moveTo(15.2f, 5.2f); lineTo(18.4f, 8.4f); lineTo(15.2f, 11.6f)
                moveTo(18.6f, 15.6f); lineTo(5.6f, 15.6f)
                moveTo(8.8f, 12.4f); lineTo(5.6f, 15.6f); lineTo(8.8f, 18.8f)
            }
        }
    }

    val MoreVert: ImageVector by lazy {
        icon("MoreVert") {
            fillPath {
                circle(12f, 6.2f, 1.65f)
                circle(12f, 12f, 1.65f)
                circle(12f, 17.8f, 1.65f)
            }
        }
    }

    val MoreHoriz: ImageVector by lazy {
        icon("MoreHoriz") {
            fillPath {
                circle(6.2f, 12f, 1.65f)
                circle(12f, 12f, 1.65f)
                circle(17.8f, 12f, 1.65f)
            }
        }
    }

    val Add: ImageVector by lazy {
        icon("Add") {
            strokePath(width = 1.9f) {
                moveTo(12f, 5.8f); lineTo(12f, 18.2f)
                moveTo(5.8f, 12f); lineTo(18.2f, 12f)
            }
        }
    }

    val Remove: ImageVector by lazy {
        icon("Remove") {
            strokePath(width = 1.9f) {
                moveTo(5.8f, 12f); lineTo(18.2f, 12f)
            }
        }
    }

    val FormatListBulleted: ImageVector by lazy {
        icon("FormatListBulleted", autoMirror = true) {
            fillPath {
                circle(5.0f, 6.8f, 1.25f)
                circle(5.0f, 12f, 1.25f)
                circle(5.0f, 17.2f, 1.25f)
            }
            strokePath(width = 1.85f) {
                moveTo(9.0f, 6.8f); lineTo(19.4f, 6.8f)
                moveTo(9.0f, 12f); lineTo(19.4f, 12f)
                moveTo(9.0f, 17.2f); lineTo(19.4f, 17.2f)
            }
        }
    }

    val Bedtime: ImageVector by lazy {
        icon("Bedtime") {
            strokePath {
                moveTo(14.6f, 4.1f)
                arcTo(8.1f, 8.1f, 0f, true, false, 19.9f, 14.6f)
                arcTo(6.3f, 6.3f, 0f, false, true, 14.6f, 4.1f)
                close()
            }
        }
    }

    val Headphones: ImageVector by lazy {
        icon("Headphones") {
            strokePath {
                moveTo(4.2f, 13.8f)
                lineTo(4.2f, 12.0f)
                arcTo(7.8f, 7.8f, 0f, false, true, 19.8f, 12.0f)
                lineTo(19.8f, 13.8f)
                roundRect(3.6f, 12.8f, 7.8f, 19.4f, 2.0f)
                roundRect(16.2f, 12.8f, 20.4f, 19.4f, 2.0f)
            }
        }
    }

    val CalendarMonth: ImageVector by lazy {
        icon("CalendarMonth") {
            strokePath {
                roundRect(3.6f, 5.2f, 20.4f, 20.2f, 3.0f)
                moveTo(8.2f, 3.2f); lineTo(8.2f, 6.6f)
                moveTo(15.8f, 3.2f); lineTo(15.8f, 6.6f)
                moveTo(3.8f, 9.8f); lineTo(20.2f, 9.8f)
            }
            fillPath {
                circle(8.0f, 13.4f, 1.05f)
                circle(12.0f, 13.4f, 1.05f)
                circle(16.0f, 13.4f, 1.05f)
                circle(8.0f, 16.8f, 1.05f)
                circle(12.0f, 16.8f, 1.05f)
                circle(16.0f, 16.8f, 1.05f)
            }
        }
    }

    val Subtitles: ImageVector by lazy {
        icon("Subtitles") {
            strokePath {
                roundRect(3.0f, 5.0f, 21.0f, 19.0f, 3.0f)
                moveTo(6.4f, 12.0f); lineTo(11.4f, 12.0f)
                moveTo(14.2f, 12.0f); lineTo(17.6f, 12.0f)
                moveTo(6.4f, 15.2f); lineTo(9.8f, 15.2f)
                moveTo(12.6f, 15.2f); lineTo(17.6f, 15.2f)
            }
        }
    }

    val OpenInFull: ImageVector by lazy {
        icon("OpenInFull") {
            strokePath(width = 1.85f) {
                moveTo(13.8f, 4.6f); lineTo(19.4f, 4.6f); lineTo(19.4f, 10.2f)
                moveTo(19.2f, 4.8f); lineTo(13.8f, 10.2f)
                moveTo(10.2f, 19.4f); lineTo(4.6f, 19.4f); lineTo(4.6f, 13.8f)
                moveTo(4.8f, 19.2f); lineTo(10.2f, 13.8f)
            }
        }
    }

    val Repeat: ImageVector by lazy {
        icon("Repeat") {
            strokePath(width = 1.85f) {
                moveTo(5.0f, 10.6f)
                lineTo(5.0f, 9.2f)
                arcTo(2.6f, 2.6f, 0f, false, true, 7.6f, 6.6f)
                lineTo(18.6f, 6.6f)
                moveTo(15.8f, 4.0f); lineTo(18.8f, 6.6f); lineTo(15.8f, 9.2f)

                moveTo(19.0f, 13.4f)
                lineTo(19.0f, 14.8f)
                arcTo(2.6f, 2.6f, 0f, false, true, 16.4f, 17.4f)
                lineTo(5.4f, 17.4f)
                moveTo(8.2f, 14.8f); lineTo(5.2f, 17.4f); lineTo(8.2f, 20.0f)
            }
        }
    }

    val Delete: ImageVector by lazy {
        icon("Delete") {
            strokePath {
                moveTo(4.6f, 6.8f); lineTo(19.4f, 6.8f)
                moveTo(9.0f, 6.8f)
                lineTo(9.0f, 5.2f)
                arcTo(1.8f, 1.8f, 0f, false, true, 10.8f, 3.4f)
                lineTo(13.2f, 3.4f)
                arcTo(1.8f, 1.8f, 0f, false, true, 15.0f, 5.2f)
                lineTo(15.0f, 6.8f)

                moveTo(6.6f, 7.0f)
                lineTo(7.5f, 18.0f)
                arcTo(2.4f, 2.4f, 0f, false, false, 9.9f, 20.2f)
                lineTo(14.1f, 20.2f)
                arcTo(2.4f, 2.4f, 0f, false, false, 16.5f, 18.0f)
                lineTo(17.4f, 7.0f)

                moveTo(10.2f, 10.6f); lineTo(10.4f, 16.4f)
                moveTo(13.8f, 10.6f); lineTo(13.6f, 16.4f)
            }
        }
    }

    // ==================== 榜单、片单、云同步、账号与设置 ====================

    val Leaderboard: ImageVector by lazy {
        icon("Leaderboard") {
            strokePath {
                roundRect(3.2f, 10.8f, 8.2f, 19.6f, 1.8f)
                roundRect(9.5f, 4.6f, 14.5f, 19.6f, 1.8f)
                roundRect(15.8f, 13.2f, 20.8f, 19.6f, 1.8f)
            }
        }
    }

    val Bookmark: ImageVector by lazy {
        icon("Bookmark") {
            strokePath {
                moveTo(6.2f, 6.4f)
                arcTo(2.8f, 2.8f, 0f, false, true, 9.0f, 3.6f)
                lineTo(15.0f, 3.6f)
                arcTo(2.8f, 2.8f, 0f, false, true, 17.8f, 6.4f)
                lineTo(17.8f, 19.4f)
                quadTo(17.8f, 20.5f, 16.8f, 19.9f)
                lineTo(12.6f, 17.1f)
                quadTo(12.0f, 16.7f, 11.4f, 17.1f)
                lineTo(7.2f, 19.9f)
                quadTo(6.2f, 20.5f, 6.2f, 19.4f)
                close()
            }
        }
    }

    val Bookmarks: ImageVector by lazy {
        icon("Bookmarks") {
            strokePath {
                moveTo(5.2f, 8.2f)
                arcTo(2.5f, 2.5f, 0f, false, true, 7.7f, 5.7f)
                lineTo(13.3f, 5.7f)
                arcTo(2.5f, 2.5f, 0f, false, true, 15.8f, 8.2f)
                lineTo(15.8f, 19.6f)
                quadTo(15.8f, 20.5f, 15.0f, 20.0f)
                lineTo(11.0f, 17.4f)
                quadTo(10.5f, 17.1f, 10.0f, 17.4f)
                lineTo(6.0f, 20.0f)
                quadTo(5.2f, 20.5f, 5.2f, 19.6f)
                close()

                moveTo(8.8f, 3.4f)
                lineTo(16.2f, 3.4f)
                arcTo(2.5f, 2.5f, 0f, false, true, 18.7f, 5.9f)
                lineTo(18.7f, 16.8f)
            }
        }
    }

    val History: ImageVector by lazy {
        icon("History") {
            strokePath {
                moveTo(4.2f, 11.4f)
                arcTo(8.0f, 8.0f, 0f, true, true, 6.4f, 17.6f)
                moveTo(4.1f, 7.6f); lineTo(4.1f, 11.5f); lineTo(8.0f, 11.5f)
                moveTo(12.2f, 7.8f); lineTo(12.2f, 12.1f); lineTo(15.3f, 14.0f)
            }
        }
    }

    val Cloud: ImageVector by lazy {
        icon("Cloud") {
            strokePath { cloudOutline() }
        }
    }

    val CloudDone: ImageVector by lazy {
        icon("CloudDone") {
            strokePath {
                cloudOutline()
                moveTo(9.2f, 13.8f)
                lineTo(11.1f, 15.6f)
                lineTo(15.1f, 11.4f)
            }
        }
    }

    val CloudSync: ImageVector by lazy {
        icon("CloudSync") {
            strokePath {
                cloudOutline(yOffset = -1.2f)
                moveTo(9.3f, 18.6f)
                arcTo(3.0f, 3.0f, 0f, false, true, 14.4f, 17.4f)
                moveTo(14.7f, 19.2f)
                arcTo(3.0f, 3.0f, 0f, false, true, 9.6f, 20.4f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings") {
            strokePath {
                circle(12f, 12f, 2.8f)
                val outer = 8.9f
                val inner = 6.7f
                val pts = ArrayList<Pair<Float, Float>>(24)
                for (i in 0 until 6) {
                    val base = i * 60.0 - 90.0
                    val angles = doubleArrayOf(base - 15.0, base - 9.0, base + 9.0, base + 15.0)
                    val radii = floatArrayOf(inner, outer, outer, inner)
                    for (k in 0..3) {
                        val rad = Math.toRadians(angles[k])
                        pts.add((12f + radii[k] * cos(rad).toFloat()) to (12f + radii[k] * sin(rad).toFloat()))
                    }
                }
                roundedPolygon(pts, cornerRadius = { 0.85f })
            }
        }
    }

    val Palette: ImageVector by lazy {
        icon("Palette") {
            strokePath {
                moveTo(12f, 3.4f)
                arcTo(8.6f, 8.6f, 0f, false, false, 3.4f, 12f)
                arcTo(8.6f, 8.6f, 0f, false, false, 12f, 20.6f)
                arcTo(2.0f, 2.0f, 0f, false, false, 14.0f, 18.6f)
                curveTo(14.0f, 18.0f, 13.7f, 17.5f, 13.5f, 17.1f)
                curveTo(13.2f, 16.5f, 13.6f, 15.6f, 14.4f, 15.6f)
                lineTo(16.4f, 15.6f)
                arcTo(4.2f, 4.2f, 0f, false, false, 20.6f, 11.4f)
                curveTo(20.6f, 6.8f, 16.8f, 3.4f, 12f, 3.4f)
                close()
            }
            fillPath {
                circle(8.1f, 11.5f, 1.25f)
                circle(10.6f, 7.8f, 1.25f)
                circle(15.2f, 8.4f, 1.25f)
                circle(16.7f, 12.1f, 1.15f)
            }
        }
    }

    val ManageAccounts: ImageVector by lazy {
        icon("ManageAccounts") {
            strokePath {
                circle(9.8f, 7.8f, 3.3f)
                moveTo(3.8f, 19.2f)
                curveTo(3.8f, 15.8f, 6.5f, 13.9f, 9.8f, 13.9f)
                curveTo(10.8f, 13.9f, 11.7f, 14.1f, 12.5f, 14.5f)
                circle(17.1f, 16.7f, 2.5f)
                moveTo(17.1f, 13.1f); lineTo(17.1f, 14.1f)
                moveTo(17.1f, 19.3f); lineTo(17.1f, 20.3f)
                moveTo(13.5f, 16.7f); lineTo(14.5f, 16.7f)
                moveTo(19.7f, 16.7f); lineTo(20.7f, 16.7f)
            }
        }
    }

    val Storage: ImageVector by lazy {
        icon("Storage") {
            strokePath {
                roundRect(3.4f, 4.6f, 20.6f, 10.6f, 2.8f)
                roundRect(3.4f, 13.4f, 20.6f, 19.4f, 2.8f)
            }
            fillPath {
                circle(7.2f, 7.6f, 1.15f)
                circle(7.2f, 16.4f, 1.15f)
            }
        }
    }

    val SystemUpdate: ImageVector by lazy {
        icon("SystemUpdate") {
            strokePath {
                roundRect(5.8f, 2.8f, 18.2f, 21.2f, 3.0f)
                moveTo(12f, 8.0f); lineTo(12f, 15.6f)
                moveTo(9.0f, 12.8f); lineTo(12f, 15.8f); lineTo(15.0f, 12.8f)
            }
        }
    }

    val Download: ImageVector by lazy {
        icon("Download") {
            strokePath {
                moveTo(12f, 4.2f); lineTo(12f, 14.6f)
                moveTo(8.3f, 11.1f); lineTo(12f, 14.8f); lineTo(15.7f, 11.1f)
                moveTo(4.8f, 16.4f); lineTo(4.8f, 18.0f)
                arcTo(2.0f, 2.0f, 0f, false, false, 6.8f, 20.0f)
                lineTo(17.2f, 20.0f)
                arcTo(2.0f, 2.0f, 0f, false, false, 19.2f, 18.0f)
                lineTo(19.2f, 16.4f)
            }
        }
    }

    val DownloadDone: ImageVector by lazy {
        icon("DownloadDone") {
            strokePath {
                moveTo(5.6f, 11.4f); lineTo(9.8f, 15.4f); lineTo(18.4f, 6.8f)
                moveTo(5.0f, 19.2f); lineTo(19.0f, 19.2f)
            }
        }
    }

    val Folder: ImageVector by lazy {
        icon("Folder") {
            strokePath {
                moveTo(3.4f, 7.8f)
                arcTo(2.0f, 2.0f, 0f, false, true, 5.4f, 5.8f)
                lineTo(9.4f, 5.8f)
                lineTo(11.3f, 8.0f)
                lineTo(18.6f, 8.0f)
                arcTo(2.0f, 2.0f, 0f, false, true, 20.6f, 10.0f)
                lineTo(20.6f, 17.2f)
                arcTo(2.0f, 2.0f, 0f, false, true, 18.6f, 19.2f)
                lineTo(5.4f, 19.2f)
                arcTo(2.0f, 2.0f, 0f, false, true, 3.4f, 17.2f)
                close()
            }
        }
    }

    val Wifi: ImageVector by lazy {
        icon("Wifi") {
            strokePath {
                moveTo(3.4f, 9.6f)
                arcTo(12.2f, 12.2f, 0f, false, true, 20.6f, 9.6f)
                moveTo(6.6f, 13.0f)
                arcTo(7.8f, 7.8f, 0f, false, true, 17.4f, 13.0f)
                moveTo(9.8f, 16.3f)
                arcTo(3.2f, 3.2f, 0f, false, true, 14.2f, 16.3f)
            }
            fillPath { circle(12f, 19.1f, 1.35f) }
        }
    }

    val VerifiedUser: ImageVector by lazy {
        icon("VerifiedUser") {
            strokePath {
                moveTo(12f, 3.1f)
                curveTo(14.7f, 4.5f, 17.2f, 5.1f, 19.3f, 5.5f)
                quadTo(20.1f, 5.7f, 20.1f, 6.6f)
                lineTo(20.1f, 11.4f)
                curveTo(20.1f, 16.1f, 16.6f, 19.2f, 12.5f, 20.7f)
                quadTo(12f, 20.9f, 11.5f, 20.7f)
                curveTo(7.4f, 19.2f, 3.9f, 16.1f, 3.9f, 11.4f)
                lineTo(3.9f, 6.6f)
                quadTo(3.9f, 5.7f, 4.7f, 5.5f)
                curveTo(6.8f, 5.1f, 9.3f, 4.5f, 12f, 3.1f)
                close()

                moveTo(8.8f, 12.1f)
                lineTo(10.9f, 14.3f)
                quadTo(11.3f, 14.7f, 11.7f, 14.3f)
                lineTo(15.5f, 10.0f)
            }
        }
    }

    val ErrorOutline: ImageVector by lazy {
        icon("ErrorOutline") {
            strokePath {
                circle(12f, 12f, 8.9f)
                moveTo(12f, 7.8f); lineTo(12f, 13.0f)
            }
            fillPath { circle(12f, 16.1f, 1.15f) }
        }
    }

    val Fire: ImageVector by lazy {
        icon("Fire") {
            strokePath {
                moveTo(12.4f, 3.0f)
                curveTo(12.9f, 6.3f, 10.3f, 8.4f, 10.3f, 11.4f)
                curveTo(10.3f, 12.8f, 11.2f, 13.8f, 12.4f, 13.8f)
                curveTo(13.7f, 13.8f, 14.5f, 12.7f, 14.5f, 11.3f)
                curveTo(14.5f, 10.5f, 14.3f, 9.8f, 13.9f, 9.1f)
                curveTo(16.3f, 10.4f, 18.2f, 12.9f, 18.2f, 15.8f)
                arcTo(6.2f, 6.2f, 0f, false, true, 5.8f, 15.8f)
                curveTo(5.8f, 12.0f, 8.4f, 9.0f, 10.6f, 6.7f)
                curveTo(11.4f, 5.8f, 12.0f, 4.6f, 12.4f, 3.0f)
                close()
            }
        }
    }

    val Comment: ImageVector by lazy {
        icon("Comment") {
            strokePath {
                moveTo(6.5f, 4.4f)
                lineTo(17.5f, 4.4f)
                arcTo(2.9f, 2.9f, 0f, false, true, 20.4f, 7.3f)
                lineTo(20.4f, 13.5f)
                arcTo(2.9f, 2.9f, 0f, false, true, 17.5f, 16.4f)
                lineTo(11.6f, 16.4f)
                lineTo(7.4f, 19.6f)
                quadTo(6.6f, 20.2f, 6.6f, 19.2f)
                lineTo(6.6f, 16.4f)
                lineTo(6.5f, 16.4f)
                arcTo(2.9f, 2.9f, 0f, false, true, 3.6f, 13.5f)
                lineTo(3.6f, 7.3f)
                arcTo(2.9f, 2.9f, 0f, false, true, 6.5f, 4.4f)
                close()

                moveTo(8.3f, 9.3f); lineTo(15.7f, 9.3f)
                moveTo(8.3f, 12.4f); lineTo(13.1f, 12.4f)
            }
        }
    }

    val Logout: ImageVector by lazy {
        icon("Logout", autoMirror = true) {
            strokePath {
                moveTo(10.8f, 4.2f)
                lineTo(6.8f, 4.2f)
                arcTo(2.8f, 2.8f, 0f, false, false, 4.0f, 7.0f)
                lineTo(4.0f, 17.0f)
                arcTo(2.8f, 2.8f, 0f, false, false, 6.8f, 19.8f)
                lineTo(10.8f, 19.8f)

                moveTo(10.4f, 12f); lineTo(19.6f, 12f)
                moveTo(16.2f, 8.4f); lineTo(19.8f, 12f); lineTo(16.2f, 15.6f)
            }
        }
    }

    val PhoneAndroid: ImageVector by lazy {
        icon("PhoneAndroid") {
            strokePath {
                roundRect(6.2f, 2.8f, 17.8f, 21.2f, 3.0f)
                moveTo(10.2f, 18.0f); lineTo(13.8f, 18.0f)
            }
        }
    }

    val QrCode: ImageVector by lazy {
        icon("QrCode") {
            strokePath {
                roundRect(3.6f, 3.6f, 10.2f, 10.2f, 1.8f)
                roundRect(13.8f, 3.6f, 20.4f, 10.2f, 1.8f)
                roundRect(3.6f, 13.8f, 10.2f, 20.4f, 1.8f)
            }
            fillPath {
                circle(6.9f, 6.9f, 1.15f)
                circle(17.1f, 6.9f, 1.15f)
                circle(6.9f, 17.1f, 1.15f)
                roundRect(13.5f, 13.5f, 16.3f, 16.3f, 0.85f)
                roundRect(17.7f, 13.5f, 20.5f, 16.3f, 0.85f)
                roundRect(13.5f, 17.7f, 16.3f, 20.5f, 0.85f)
                roundRect(17.7f, 17.7f, 20.5f, 20.5f, 0.85f)
            }
        }
    }

    // ==================== 矢量构造辅助 ====================

    private fun icon(name: String, autoMirror: Boolean = false, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = "AppIcons.$name",
            defaultWidth = VIEWPORT.dp,
            defaultHeight = VIEWPORT.dp,
            viewportWidth = VIEWPORT,
            viewportHeight = VIEWPORT,
            autoMirror = autoMirror,
        ).apply(block).build()

    private fun ImageVector.Builder.strokePath(width: Float = STROKE, block: PathBuilder.() -> Unit) {
        path(
            stroke = InkBrush,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun ImageVector.Builder.fillPath(evenOdd: Boolean = false, block: PathBuilder.() -> Unit) {
        path(
            fill = InkBrush,
            pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
            pathBuilder = block,
        )
    }

    private fun PathBuilder.roundRect(left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
        val r = radius.coerceAtMost(minOf(right - left, bottom - top) / 2f)
        moveTo(left + r, top)
        lineTo(right - r, top)
        arcTo(r, r, 0f, false, true, right, top + r)
        lineTo(right, bottom - r)
        arcTo(r, r, 0f, false, true, right - r, bottom)
        lineTo(left + r, bottom)
        arcTo(r, r, 0f, false, true, left, bottom - r)
        lineTo(left, top + r)
        arcTo(r, r, 0f, false, true, left + r, top)
        close()
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, false, true, cx - r, cy)
        arcTo(r, r, 0f, false, true, cx + r, cy)
        close()
    }

    private fun PathBuilder.roundedStar(cx: Float, cy: Float, outerR: Float, innerR: Float) {
        val pts = List(10) { i ->
            val r = if (i % 2 == 0) outerR else innerR
            val angle = Math.toRadians(-90.0 + i * 36.0)
            (cx + (r * cos(angle)).toFloat()) to (cy + (r * sin(angle)).toFloat())
        }
        for (i in pts.indices) {
            val prev = pts[(i + 9) % 10]
            val curr = pts[i]
            val next = pts[(i + 1) % 10]
            val cut = if (i % 2 == 0) 0.28f else 0.22f
            val sx = curr.first + (prev.first - curr.first) * cut
            val sy = curr.second + (prev.second - curr.second) * cut
            val ex = curr.first + (next.first - curr.first) * cut
            val ey = curr.second + (next.second - curr.second) * cut
            if (i == 0) moveTo(sx, sy) else lineTo(sx, sy)
            quadTo(curr.first, curr.second, ex, ey)
        }
        close()
    }

    private fun PathBuilder.roundedPolygon(points: List<Pair<Float, Float>>, cornerRadius: (Int) -> Float) {
        val n = points.size
        for (i in 0 until n) {
            val prev = points[(i + n - 1) % n]
            val curr = points[i]
            val next = points[(i + 1) % n]
            val dPrev = hypot(prev.first - curr.first, prev.second - curr.second)
            val dNext = hypot(next.first - curr.first, next.second - curr.second)
            val r = cornerRadius(i).coerceAtMost(minOf(dPrev, dNext) * 0.46f)
            val sx = curr.first + (prev.first - curr.first) / dPrev * r
            val sy = curr.second + (prev.second - curr.second) / dPrev * r
            val ex = curr.first + (next.first - curr.first) / dNext * r
            val ey = curr.second + (next.second - curr.second) / dNext * r
            if (i == 0) moveTo(sx, sy) else lineTo(sx, sy)
            quadTo(curr.first, curr.second, ex, ey)
        }
        close()
    }

    private fun PathBuilder.cloudOutline(yOffset: Float = 0f) {
        moveTo(7.4f, 18.2f + yOffset)
        lineTo(16.8f, 18.2f + yOffset)
        arcTo(3.7f, 3.7f, 0f, false, false, 17.5f, 10.9f + yOffset)
        arcTo(5.3f, 5.3f, 0f, false, false, 7.2f, 9.7f + yOffset)
        arcTo(4.3f, 4.3f, 0f, false, false, 7.4f, 18.2f + yOffset)
        close()
    }
}
