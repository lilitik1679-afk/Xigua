package com.example.ruichekong.ui.components.icons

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
 * 瑞行极简线性矢量图标集（统一 24dp 视口、1.65dp 圆角描边、零位图、零 Emoji）
 */
object RuiIcons {

    private val StrokeBrush = SolidColor(Color.Black)
    private const val STROKE_WIDTH = 1.65f

    private fun linearIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

    private fun ImageVector.Builder.strokePath(block: PathBuilder.() -> Unit) {
        path(
            fill = null,
            pathFillType = PathFillType.NonZero,
            stroke = StrokeBrush,
            strokeLineWidth = STROKE_WIDTH,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun ImageVector.Builder.roundedRectPath(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        r: Float,
    ) {
        strokePath {
            moveTo(left + r, top)
            horizontalLineTo(right - r)
            quadTo(right, top, right, top + r)
            verticalLineTo(bottom - r)
            quadTo(right, bottom, right - r, bottom)
            horizontalLineTo(left + r)
            quadTo(left, bottom, left, bottom - r)
            verticalLineTo(top + r)
            quadTo(left, top, left + r, top)
            close()
        }
    }

    val CarControl: ImageVector by lazy {
        linearIcon("RuiCarControl") {
            strokePath {
                moveTo(5.2f, 11.0f)
                lineTo(6.7f, 6.4f)
                curveTo(7.1f, 5.2f, 8.2f, 4.4f, 9.5f, 4.4f)
                horizontalLineTo(14.5f)
                curveTo(15.8f, 4.4f, 16.9f, 5.2f, 17.3f, 6.4f)
                lineTo(18.8f, 11.0f)
            }
            strokePath {
                moveTo(3.2f, 10.1f)
                lineTo(5.0f, 10.7f)
                moveTo(20.8f, 10.1f)
                lineTo(19.0f, 10.7f)
            }
            strokePath {
                moveTo(4.6f, 11.0f)
                horizontalLineTo(19.4f)
                curveTo(20.5f, 11.0f, 21.3f, 11.9f, 21.3f, 13.0f)
                verticalLineTo(16.0f)
                curveTo(21.3f, 16.9f, 20.6f, 17.6f, 19.7f, 17.6f)
                horizontalLineTo(4.3f)
                curveTo(3.4f, 17.6f, 2.7f, 16.9f, 2.7f, 16.0f)
                verticalLineTo(13.0f)
                curveTo(2.7f, 11.9f, 3.5f, 11.0f, 4.6f, 11.0f)
                close()
            }
            strokePath {
                moveTo(5.0f, 17.6f)
                verticalLineTo(19.2f)
                curveTo(5.0f, 19.8f, 5.4f, 20.2f, 6.0f, 20.2f)
                horizontalLineTo(7.1f)
                curveTo(7.7f, 20.2f, 8.1f, 19.8f, 8.1f, 19.2f)
                verticalLineTo(17.6f)
                moveTo(15.9f, 17.6f)
                verticalLineTo(19.2f)
                curveTo(15.9f, 19.8f, 16.3f, 20.2f, 16.9f, 20.2f)
                horizontalLineTo(18.0f)
                curveTo(18.6f, 20.2f, 19.0f, 19.8f, 19.0f, 19.2f)
                verticalLineTo(17.6f)
            }
            strokePath {
                moveTo(6.2f, 14.3f)
                horizontalLineTo(8.3f)
                moveTo(15.7f, 14.3f)
                horizontalLineTo(17.8f)
            }
        }
    }

    val WidgetGrid: ImageVector by lazy {
        linearIcon("RuiWidgetGrid") {
            roundedRectPath(3.6f, 3.6f, 10.6f, 12.0f, 2.0f)
            roundedRectPath(13.4f, 3.6f, 20.4f, 9.0f, 2.0f)
            roundedRectPath(3.6f, 14.8f, 10.6f, 20.4f, 2.0f)
            roundedRectPath(13.4f, 11.8f, 20.4f, 20.4f, 2.0f)
        }
    }

    val Profile: ImageVector by lazy {
        linearIcon("RuiProfile") {
            strokePath {
                moveTo(12.0f, 4.5f)
                curveTo(14.04f, 4.5f, 15.7f, 6.16f, 15.7f, 8.2f)
                curveTo(15.7f, 10.24f, 14.04f, 11.9f, 12.0f, 11.9f)
                curveTo(9.96f, 11.9f, 8.3f, 10.24f, 8.3f, 8.2f)
                curveTo(8.3f, 6.16f, 9.96f, 4.5f, 12.0f, 4.5f)
                close()
            }
            strokePath {
                moveTo(4.8f, 19.6f)
                curveTo(5.6f, 16.3f, 8.5f, 14.4f, 12.0f, 14.4f)
                curveTo(15.5f, 14.4f, 18.4f, 16.3f, 19.2f, 19.6f)
            }
        }
    }

    val Lock: ImageVector by lazy {
        linearIcon("RuiLock") {
            roundedRectPath(5.0f, 10.6f, 19.0f, 20.2f, 2.4f)
            strokePath {
                moveTo(8.2f, 10.6f)
                verticalLineTo(7.6f)
                curveTo(8.2f, 5.5f, 9.9f, 3.8f, 12.0f, 3.8f)
                curveTo(14.1f, 3.8f, 15.8f, 5.5f, 15.8f, 7.6f)
                verticalLineTo(10.6f)
                moveTo(12.0f, 14.4f)
                verticalLineTo(16.6f)
            }
        }
    }

    val Unlock: ImageVector by lazy {
        linearIcon("RuiUnlock") {
            roundedRectPath(5.0f, 10.6f, 19.0f, 20.2f, 2.4f)
            strokePath {
                moveTo(8.2f, 10.6f)
                verticalLineTo(7.6f)
                curveTo(8.2f, 5.5f, 9.9f, 3.8f, 12.0f, 3.8f)
                curveTo(13.8f, 3.8f, 15.3f, 5.0f, 15.7f, 6.7f)
                moveTo(12.0f, 14.4f)
                verticalLineTo(16.6f)
            }
        }
    }

    val Climate: ImageVector by lazy {
        linearIcon("RuiClimate") {
            // 精致四叶汽车空调风轮
            strokePath {
                moveTo(12.0f, 12.0f)
                curveTo(12.0f, 8.7f, 14.3f, 6.2f, 16.9f, 6.2f)
                curveTo(18.6f, 6.2f, 19.6f, 7.2f, 19.6f, 8.5f)
                curveTo(19.6f, 10.2f, 18.2f, 12.0f, 15.2f, 12.0f)
                horizontalLineTo(12.0f)
                close()
            }
            strokePath {
                moveTo(12.0f, 12.0f)
                curveTo(15.3f, 12.0f, 17.8f, 14.3f, 17.8f, 16.9f)
                curveTo(17.8f, 18.6f, 16.8f, 19.6f, 15.5f, 19.6f)
                curveTo(13.8f, 19.6f, 12.0f, 18.2f, 12.0f, 15.2f)
                verticalLineTo(12.0f)
                close()
            }
            strokePath {
                moveTo(12.0f, 12.0f)
                curveTo(12.0f, 15.3f, 9.7f, 17.8f, 7.1f, 17.8f)
                curveTo(5.4f, 17.8f, 4.4f, 16.8f, 4.4f, 15.5f)
                curveTo(4.4f, 13.8f, 5.8f, 12.0f, 8.8f, 12.0f)
                horizontalLineTo(12.0f)
                close()
            }
            strokePath {
                moveTo(12.0f, 12.0f)
                curveTo(8.7f, 12.0f, 6.2f, 9.7f, 6.2f, 7.1f)
                curveTo(6.2f, 5.4f, 7.2f, 4.4f, 8.5f, 4.4f)
                curveTo(10.2f, 4.4f, 12.0f, 5.8f, 12.0f, 8.8f)
                verticalLineTo(12.0f)
                close()
            }
        }
    }

    val Window: ImageVector by lazy {
        linearIcon("RuiWindow") {
            strokePath {
                moveTo(4.5f, 18.8f)
                horizontalLineTo(19.5f)
                verticalLineTo(6.2f)
                curveTo(19.5f, 5.4f, 18.8f, 4.8f, 18.0f, 4.8f)
                horizontalLineTo(11.2f)
                lineTo(5.2f, 10.8f)
                curveTo(4.7f, 11.3f, 4.5f, 11.9f, 4.5f, 12.6f)
                verticalLineTo(18.8f)
                close()
                moveTo(4.8f, 12.6f)
                horizontalLineTo(19.2f)
                moveTo(12.0f, 14.8f)
                verticalLineTo(16.6f)
            }
        }
    }

    val WindowVent: ImageVector by lazy {
        linearIcon("RuiWindowVent") {
            // 车窗微降留缝 + 上升透气气流
            strokePath {
                moveTo(4.5f, 18.8f)
                horizontalLineTo(19.5f)
                verticalLineTo(8.2f)
                curveTo(19.5f, 7.4f, 18.8f, 6.8f, 18.0f, 6.8f)
                horizontalLineTo(11.2f)
                lineTo(5.2f, 12.8f)
                curveTo(4.7f, 13.3f, 4.5f, 13.9f, 4.5f, 14.6f)
                close()
                moveTo(4.8f, 14.8f)
                horizontalLineTo(19.2f)
            }
            strokePath {
                moveTo(8.6f, 3.6f)
                curveTo(8.0f, 4.6f, 9.2f, 5.2f, 8.6f, 6.2f)
                moveTo(12.4f, 3.2f)
                curveTo(11.8f, 4.2f, 13.0f, 4.8f, 12.4f, 5.8f)
                moveTo(16.2f, 3.6f)
                curveTo(15.6f, 4.6f, 16.8f, 5.2f, 16.2f, 6.2f)
            }
        }
    }

    val Tailgate: ImageVector by lazy {
        linearIcon("RuiTailgate") {
            // 轿跑溜背电动尾门轮廓
            strokePath {
                moveTo(3.4f, 16.8f)
                verticalLineTo(14.4f)
                curveTo(3.4f, 13.5f, 3.9f, 12.7f, 4.7f, 12.3f)
                lineTo(7.4f, 10.7f)
                horizontalLineTo(12.4f)
                moveTo(13.2f, 10.7f)
                lineTo(17.8f, 5.6f)
                moveTo(3.4f, 16.8f)
                horizontalLineTo(5.8f)
                moveTo(9.4f, 16.8f)
                horizontalLineTo(15.0f)
                moveTo(18.6f, 16.8f)
                horizontalLineTo(19.6f)
                curveTo(20.2f, 16.8f, 20.6f, 16.3f, 20.6f, 15.7f)
                verticalLineTo(13.8f)
                curveTo(20.6f, 13.0f, 20.0f, 12.4f, 19.2f, 12.3f)
                lineTo(15.2f, 11.8f)
            }
            strokePath {
                moveTo(7.6f, 15.0f)
                curveTo(8.6f, 15.0f, 9.4f, 15.8f, 9.4f, 16.8f)
                curveTo(9.4f, 17.8f, 8.6f, 18.6f, 7.6f, 18.6f)
                curveTo(6.6f, 18.6f, 5.8f, 17.8f, 5.8f, 16.8f)
                curveTo(5.8f, 15.8f, 6.6f, 15.0f, 7.6f, 15.0f)
                close()
                moveTo(16.8f, 15.0f)
                curveTo(17.8f, 15.0f, 18.6f, 15.8f, 18.6f, 16.8f)
                curveTo(18.6f, 17.8f, 17.8f, 18.6f, 16.8f, 18.6f)
                curveTo(15.8f, 18.6f, 15.0f, 17.8f, 15.0f, 16.8f)
                curveTo(15.0f, 15.8f, 15.8f, 15.0f, 16.8f, 15.0f)
                close()
            }
        }
    }

    val FindCar: ImageVector by lazy {
        linearIcon("RuiFindCar") {
            // 寻车鸣笛闪灯声波喇叭图标
            strokePath {
                moveTo(11.4f, 6.0f)
                lineTo(6.6f, 9.8f)
                horizontalLineTo(3.8f)
                curveTo(3.4f, 9.8f, 3.2f, 10.1f, 3.2f, 10.5f)
                verticalLineTo(13.5f)
                curveTo(3.2f, 13.9f, 3.4f, 14.2f, 3.8f, 14.2f)
                horizontalLineTo(6.6f)
                lineTo(11.4f, 18.0f)
                verticalLineTo(6.0f)
                close()
            }
            strokePath {
                moveTo(15.2f, 9.2f)
                curveTo(16.8f, 10.7f, 16.8f, 13.3f, 15.2f, 14.8f)
                moveTo(17.9f, 6.8f)
                curveTo(20.9f, 9.6f, 20.9f, 14.4f, 17.9f, 17.2f)
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        linearIcon("RuiArrowBack") {
            strokePath {
                moveTo(15.2f, 5.5f)
                lineTo(8.7f, 12.0f)
                lineTo(15.2f, 18.5f)
            }
        }
    }

    val SeatHeat: ImageVector by lazy {
        linearIcon("RuiSeatHeat") {
            // 极简座椅轮廓 + 加热热浪
            strokePath {
                moveTo(7.4f, 5.8f)
                lineTo(9.4f, 14.4f)
                horizontalLineTo(16.8f)
                curveTo(17.6f, 14.4f, 18.2f, 15.0f, 18.2f, 15.8f)
                verticalLineTo(17.2f)
                horizontalLineTo(8.0f)
                curveTo(7.1f, 17.2f, 6.4f, 16.6f, 6.2f, 15.7f)
                lineTo(4.6f, 8.6f)
            }
            strokePath {
                moveTo(12.2f, 11.4f)
                curveTo(11.4f, 10.2f, 13.0f, 9.0f, 12.2f, 7.6f)
                moveTo(15.4f, 11.4f)
                curveTo(14.6f, 10.2f, 16.2f, 9.0f, 15.4f, 7.6f)
                moveTo(18.6f, 11.4f)
                curveTo(17.8f, 10.2f, 19.4f, 9.0f, 18.6f, 7.6f)
            }
        }
    }

    val SeatVent: ImageVector by lazy {
        linearIcon("RuiSeatVent") {
            // 极简座椅轮廓 + 清凉通风气流
            strokePath {
                moveTo(7.4f, 5.8f)
                lineTo(9.4f, 14.4f)
                horizontalLineTo(16.8f)
                curveTo(17.6f, 14.4f, 18.2f, 15.0f, 18.2f, 15.8f)
                verticalLineTo(17.2f)
                horizontalLineTo(8.0f)
                curveTo(7.1f, 17.2f, 6.4f, 16.6f, 6.2f, 15.7f)
                lineTo(4.6f, 8.6f)
            }
            strokePath {
                moveTo(12.0f, 7.8f)
                horizontalLineTo(18.4f)
                moveTo(13.0f, 10.6f)
                horizontalLineTo(19.4f)
                moveTo(16.6f, 6.2f)
                lineTo(18.6f, 7.8f)
                lineTo(16.6f, 9.4f)
            }
        }
    }

    val SteeringWheel: ImageVector by lazy {
        linearIcon("RuiSteeringWheel") {
            strokePath {
                moveTo(12.0f, 4.2f)
                curveTo(16.3f, 4.2f, 19.8f, 7.7f, 19.8f, 12.0f)
                curveTo(19.8f, 16.3f, 16.3f, 19.8f, 12.0f, 19.8f)
                curveTo(7.7f, 19.8f, 4.2f, 16.3f, 4.2f, 12.0f)
                curveTo(4.2f, 7.7f, 7.7f, 4.2f, 12.0f, 4.2f)
                close()
                moveTo(4.8f, 11.2f)
                horizontalLineTo(9.6f)
                moveTo(14.4f, 11.2f)
                horizontalLineTo(19.2f)
                moveTo(12.0f, 14.2f)
                verticalLineTo(19.4f)
            }
            strokePath {
                moveTo(12.0f, 9.8f)
                curveTo(13.2f, 9.8f, 14.2f, 10.8f, 14.2f, 12.0f)
                curveTo(14.2f, 13.2f, 13.2f, 14.2f, 12.0f, 14.2f)
                curveTo(10.8f, 14.2f, 9.8f, 13.2f, 9.8f, 12.0f)
                curveTo(9.8f, 10.8f, 10.8f, 9.8f, 12.0f, 9.8f)
                close()
            }
        }
    }

    val DefrostFront: ImageVector by lazy {
        linearIcon("RuiDefrostFront") {
            strokePath {
                moveTo(4.2f, 15.8f)
                lineTo(6.6f, 6.8f)
                curveTo(9.8f, 5.6f, 14.2f, 5.6f, 17.4f, 6.8f)
                lineTo(19.8f, 15.8f)
                curveTo(15.0f, 14.2f, 9.0f, 14.2f, 4.2f, 15.8f)
                close()
            }
            strokePath {
                moveTo(9.2f, 18.8f)
                curveTo(8.5f, 17.5f, 9.9f, 16.2f, 9.2f, 14.8f)
                moveTo(12.0f, 18.8f)
                curveTo(11.3f, 17.5f, 12.7f, 16.2f, 12.0f, 14.8f)
                moveTo(14.8f, 18.8f)
                curveTo(14.1f, 17.5f, 15.5f, 16.2f, 14.8f, 14.8f)
            }
        }
    }

    val DefrostRear: ImageVector by lazy {
        linearIcon("RuiDefrostRear") {
            roundedRectPath(4.4f, 6.0f, 19.6f, 14.6f, 2.2f)
            strokePath {
                moveTo(9.0f, 18.8f)
                curveTo(8.4f, 17.6f, 9.6f, 16.5f, 9.0f, 15.2f)
                moveTo(12.0f, 18.8f)
                curveTo(11.4f, 17.6f, 12.6f, 16.5f, 12.0f, 15.2f)
                moveTo(15.0f, 18.8f)
                curveTo(14.4f, 17.6f, 15.6f, 16.5f, 15.0f, 15.2f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        linearIcon("RuiRefresh") {
            strokePath {
                moveTo(19.2f, 11.2f)
                curveTo(18.8f, 7.4f, 15.6f, 4.5f, 11.8f, 4.6f)
                curveTo(8.4f, 4.7f, 5.6f, 7.1f, 4.9f, 10.3f)
                moveTo(4.8f, 12.8f)
                curveTo(5.2f, 16.6f, 8.4f, 19.5f, 12.2f, 19.4f)
                curveTo(15.6f, 19.3f, 18.4f, 16.9f, 19.1f, 13.7f)
                moveTo(16.4f, 11.2f)
                horizontalLineTo(19.4f)
                verticalLineTo(8.2f)
                moveTo(7.6f, 12.8f)
                horizontalLineTo(4.6f)
                verticalLineTo(15.8f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        linearIcon("RuiBolt") {
            strokePath {
                moveTo(13.4f, 3.6f)
                lineTo(6.2f, 13.2f)
                horizontalLineTo(12.0f)
                lineTo(10.6f, 20.4f)
                lineTo(17.8f, 10.8f)
                horizontalLineTo(12.0f)
                lineTo(13.4f, 3.6f)
                close()
            }
        }
    }

    val Fuel: ImageVector by lazy {
        linearIcon("RuiFuel") {
            roundedRectPath(4.5f, 4.2f, 14.5f, 19.8f, 1.8f)
            strokePath {
                moveTo(7.2f, 8.2f)
                horizontalLineTo(11.8f)
                moveTo(14.5f, 9.0f)
                horizontalLineTo(16.5f)
                curveTo(17.4f, 9.0f, 18.1f, 9.7f, 18.1f, 10.6f)
                verticalLineTo(15.4f)
                curveTo(18.1f, 16.3f, 18.8f, 17.0f, 19.6f, 17.0f)
                curveTo(20.4f, 17.0f, 21.0f, 16.3f, 21.0f, 15.4f)
                verticalLineTo(9.4f)
                lineTo(18.2f, 6.2f)
            }
        }
    }

    val Thermometer: ImageVector by lazy {
        linearIcon("RuiThermometer") {
            strokePath {
                moveTo(14.2f, 14.1f)
                verticalLineTo(6.2f)
                curveTo(14.2f, 4.9f, 13.2f, 3.9f, 12.0f, 3.9f)
                curveTo(10.8f, 3.9f, 9.8f, 4.9f, 9.8f, 6.2f)
                verticalLineTo(14.1f)
                curveTo(8.6f, 14.9f, 8.0f, 16.4f, 8.4f, 17.8f)
                curveTo(8.8f, 19.3f, 10.3f, 20.4f, 12.0f, 20.4f)
                curveTo(13.7f, 20.4f, 15.2f, 19.3f, 15.6f, 17.8f)
                curveTo(16.0f, 16.4f, 15.4f, 14.9f, 14.2f, 14.1f)
                close()
                moveTo(12.0f, 11.0f)
                verticalLineTo(16.8f)
            }
        }
    }

    val ChevronDown: ImageVector by lazy {
        linearIcon("RuiChevronDown") {
            strokePath {
                moveTo(6.5f, 9.5f)
                lineTo(12.0f, 15.0f)
                lineTo(17.5f, 9.5f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        linearIcon("RuiChevronRight") {
            strokePath {
                moveTo(9.5f, 6.5f)
                lineTo(15.0f, 12.0f)
                lineTo(9.5f, 17.5f)
            }
        }
    }

    val Shield: ImageVector by lazy {
        linearIcon("RuiShield") {
            strokePath {
                moveTo(12.0f, 3.8f)
                lineTo(18.8f, 6.4f)
                verticalLineTo(11.8f)
                curveTo(18.8f, 16.0f, 15.9f, 19.2f, 12.0f, 20.4f)
                curveTo(8.1f, 19.2f, 5.2f, 16.0f, 5.2f, 11.8f)
                verticalLineTo(6.4f)
                lineTo(12.0f, 3.8f)
                close()
            }
        }
    }

    val Activity: ImageVector by lazy {
        linearIcon("RuiActivity") {
            strokePath {
                moveTo(3.5f, 12.0f)
                horizontalLineTo(7.2f)
                lineTo(9.8f, 5.8f)
                lineTo(14.2f, 18.2f)
                lineTo(16.8f, 12.0f)
                horizontalLineTo(20.5f)
            }
        }
    }

    val Pin: ImageVector by lazy {
        linearIcon("RuiPin") {
            strokePath {
                moveTo(12.0f, 15.5f)
                verticalLineTo(20.5f)
                moveTo(7.0f, 15.5f)
                horizontalLineTo(17.0f)
                lineTo(15.4f, 11.2f)
                verticalLineTo(6.0f)
                horizontalLineTo(16.8f)
                verticalLineTo(4.2f)
                horizontalLineTo(7.2f)
                verticalLineTo(6.0f)
                horizontalLineTo(8.6f)
                verticalLineTo(11.2f)
                lineTo(7.0f, 15.5f)
                close()
            }
        }
    }

    val Plus: ImageVector by lazy {
        linearIcon("RuiPlus") {
            strokePath {
                moveTo(12.0f, 5.5f)
                verticalLineTo(18.5f)
                moveTo(5.5f, 12.0f)
                horizontalLineTo(18.5f)
            }
        }
    }

    val Minus: ImageVector by lazy {
        linearIcon("RuiMinus") {
            strokePath {
                moveTo(5.5f, 12.0f)
                horizontalLineTo(18.5f)
            }
        }
    }

    val Close: ImageVector by lazy {
        linearIcon("RuiClose") {
            strokePath {
                moveTo(6.5f, 6.5f)
                lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f)
                lineTo(6.5f, 17.5f)
            }
        }
    }

    val Snowflake: ImageVector by lazy {
        linearIcon("RuiSnowflake") {
            strokePath {
                moveTo(12.0f, 3.6f)
                verticalLineTo(20.4f)
                moveTo(4.7f, 7.8f)
                lineTo(19.3f, 16.2f)
                moveTo(19.3f, 7.8f)
                lineTo(4.7f, 16.2f)
                moveTo(9.8f, 5.4f)
                lineTo(12.0f, 7.4f)
                lineTo(14.2f, 5.4f)
                moveTo(9.8f, 18.6f)
                lineTo(12.0f, 16.6f)
                lineTo(14.2f, 18.6f)
            }
        }
    }

    val HeatWave: ImageVector by lazy {
        linearIcon("RuiHeatWave") {
            strokePath {
                moveTo(12.0f, 3.8f)
                curveTo(12.0f, 3.8f, 16.8f, 8.2f, 16.8f, 13.0f)
                curveTo(16.8f, 16.2f, 14.6f, 19.2f, 12.0f, 19.2f)
                curveTo(9.4f, 19.2f, 7.2f, 16.2f, 7.2f, 13.0f)
                curveTo(7.2f, 8.2f, 12.0f, 3.8f, 12.0f, 3.8f)
                close()
                moveTo(12.0f, 11.4f)
                curveTo(12.0f, 11.4f, 14.0f, 13.2f, 14.0f, 15.0f)
                curveTo(14.0f, 16.3f, 13.1f, 17.2f, 12.0f, 17.2f)
                curveTo(10.9f, 17.2f, 10.0f, 16.3f, 10.0f, 15.0f)
                curveTo(10.0f, 13.2f, 12.0f, 11.4f, 12.0f, 11.4f)
                close()
            }
        }
    }

    val AirPurify: ImageVector by lazy {
        linearIcon("RuiAirPurify") {
            strokePath {
                moveTo(5.0f, 16.8f)
                curveTo(5.6f, 10.2f, 10.8f, 5.4f, 18.8f, 5.2f)
                curveTo(18.6f, 13.0f, 14.0f, 18.0f, 7.4f, 18.4f)
                close()
                moveTo(5.2f, 18.8f)
                lineTo(13.2f, 10.8f)
            }
        }
    }

    val Tyre: ImageVector by lazy {
        linearIcon("RuiTyre") {
            // 极简线性车轮与胎压轮廓
            strokePath {
                moveTo(12.0f, 3.8f)
                curveTo(16.53f, 3.8f, 20.2f, 7.47f, 20.2f, 12.0f)
                curveTo(20.2f, 16.53f, 16.53f, 20.2f, 12.0f, 20.2f)
                curveTo(7.47f, 20.2f, 3.8f, 16.53f, 3.8f, 12.0f)
                curveTo(3.8f, 7.47f, 7.47f, 3.8f, 12.0f, 3.8f)
                close()
            }
            strokePath {
                moveTo(12.0f, 8.2f)
                curveTo(14.1f, 8.2f, 15.8f, 9.9f, 15.8f, 12.0f)
                curveTo(15.8f, 14.1f, 14.1f, 15.8f, 12.0f, 15.8f)
                curveTo(9.9f, 15.8f, 8.2f, 14.1f, 8.2f, 12.0f)
                curveTo(8.2f, 9.9f, 9.9f, 8.2f, 12.0f, 8.2f)
                close()
                moveTo(12.0f, 3.8f)
                verticalLineTo(8.2f)
                moveTo(15.6f, 13.8f)
                lineTo(19.2f, 15.8f)
                moveTo(8.4f, 13.8f)
                lineTo(4.8f, 15.8f)
            }
        }
    }

    val EngineStart: ImageVector by lazy {
        linearIcon("RuiEngineStart") {
            strokePath {
                moveTo(12.0f, 3.6f)
                verticalLineTo(11.4f)
                moveTo(7.6f, 6.3f)
                curveTo(5.4f, 7.8f, 4.2f, 10.3f, 4.5f, 13.1f)
                curveTo(4.9f, 16.8f, 8.0f, 19.8f, 11.8f, 19.9f)
                curveTo(16.0f, 20.0f, 19.5f, 16.6f, 19.5f, 12.4f)
                curveTo(19.5f, 9.8f, 18.2f, 7.6f, 16.4f, 6.3f)
            }
        }
    }

    val Logout: ImageVector by lazy {
        linearIcon("RuiLogout") {
            strokePath {
                moveTo(10.0f, 4.6f)
                horizontalLineTo(6.2f)
                curveTo(5.2f, 4.6f, 4.4f, 5.4f, 4.4f, 6.4f)
                verticalLineTo(17.6f)
                curveTo(4.4f, 18.6f, 5.2f, 19.4f, 6.2f, 19.4f)
                horizontalLineTo(10.0f)
                moveTo(15.2f, 8.2f)
                lineTo(19.2f, 12.0f)
                lineTo(15.2f, 15.8f)
                moveTo(9.4f, 12.0f)
                horizontalLineTo(19.0f)
            }
        }
    }

    val Bell: ImageVector by lazy {
        linearIcon("RuiBell") {
            strokePath {
                moveTo(6.4f, 10.2f)
                curveTo(6.4f, 7.0f, 8.9f, 4.5f, 12.0f, 4.5f)
                curveTo(15.1f, 4.5f, 17.6f, 7.0f, 17.6f, 10.2f)
                verticalLineTo(13.6f)
                curveTo(17.6f, 14.8f, 18.1f, 15.9f, 19.1f, 16.6f)
                horizontalLineTo(4.9f)
                curveTo(5.9f, 15.9f, 6.4f, 14.8f, 6.4f, 13.6f)
                verticalLineTo(10.2f)
                close()
                moveTo(9.8f, 19.2f)
                curveTo(10.4f, 20.1f, 11.2f, 20.5f, 12.0f, 20.5f)
                curveTo(12.8f, 20.5f, 13.6f, 20.1f, 14.2f, 19.2f)
            }
        }
    }

    /** 座椅加热三道热浪（与奇瑞官方座舱俯视图圆形按键一致） */
    val HeatWaves: ImageVector by lazy {
        linearIcon("RuiHeatWaves") {
            strokePath {
                moveTo(7.8f, 17.2f)
                curveTo(6.6f, 14.8f, 9.0f, 12.4f, 7.8f, 9.8f)
                curveTo(7.2f, 8.6f, 7.4f, 7.4f, 8.1f, 6.6f)
                moveTo(12.0f, 17.2f)
                curveTo(10.8f, 14.8f, 13.2f, 12.4f, 12.0f, 9.8f)
                curveTo(11.4f, 8.6f, 11.6f, 7.4f, 12.3f, 6.6f)
                moveTo(16.2f, 17.2f)
                curveTo(15.0f, 14.8f, 17.4f, 12.4f, 16.2f, 9.8f)
                curveTo(15.6f, 8.6f, 15.8f, 7.4f, 16.5f, 6.6f)
            }
        }
    }

    /** 座椅通风三叶清风风扇（与奇瑞官方座舱俯视图圆形按键一致） */
    val FanBlades: ImageVector by lazy {
        linearIcon("RuiFanBlades") {
            strokePath {
                moveTo(12.0f, 12.0f)
                curveTo(10.4f, 9.6f, 10.6f, 5.8f, 12.6f, 5.2f)
                curveTo(14.6f, 4.6f, 15.6f, 7.8f, 12.0f, 12.0f)
                close()
            }
            strokePath {
                moveTo(12.0f, 12.0f)
                curveTo(14.8f, 11.6f, 18.2f, 13.4f, 17.9f, 15.5f)
                curveTo(17.6f, 17.6f, 14.2f, 17.2f, 12.0f, 12.0f)
                close()
            }
            strokePath {
                moveTo(12.0f, 12.0f)
                curveTo(10.8f, 14.6f, 7.4f, 16.8f, 5.9f, 15.3f)
                curveTo(4.4f, 13.8f, 6.8f, 11.0f, 12.0f, 12.0f)
                close()
            }
        }
    }

    /** 方向盘加热（方向盘轮廓 + 右上角三道微热浪，对标官方座舱图标） */
    val SteeringHeat: ImageVector by lazy {
        linearIcon("RuiSteeringHeat") {
            strokePath {
                moveTo(18.8f, 13.2f)
                curveTo(18.5f, 16.9f, 15.4f, 19.8f, 11.6f, 19.8f)
                curveTo(7.6f, 19.8f, 4.4f, 16.6f, 4.4f, 12.6f)
                curveTo(4.4f, 8.7f, 7.4f, 5.6f, 11.2f, 5.4f)
                moveTo(5.0f, 12.0f)
                horizontalLineTo(9.4f)
                moveTo(13.8f, 12.0f)
                horizontalLineTo(18.4f)
                moveTo(11.6f, 14.6f)
                verticalLineTo(19.5f)
            }
            strokePath {
                moveTo(11.6f, 10.6f)
                curveTo(12.7f, 10.6f, 13.6f, 11.5f, 13.6f, 12.6f)
                curveTo(13.6f, 13.7f, 12.7f, 14.6f, 11.6f, 14.6f)
                curveTo(10.5f, 14.6f, 9.6f, 13.7f, 9.6f, 12.6f)
                curveTo(9.6f, 11.5f, 10.5f, 10.6f, 11.6f, 10.6f)
                close()
            }
            strokePath {
                moveTo(14.5f, 9.0f)
                curveTo(13.9f, 7.6f, 15.1f, 6.2f, 14.5f, 4.6f)
                moveTo(17.2f, 9.0f)
                curveTo(16.6f, 7.6f, 17.8f, 6.2f, 17.2f, 4.6f)
                moveTo(19.9f, 9.0f)
                curveTo(19.3f, 7.6f, 20.5f, 6.2f, 19.9f, 4.6f)
            }
        }
    }

    /** 校准/参数调节三滑杆图标 */
    val Sliders: ImageVector by lazy {
        linearIcon("RuiSliders") {
            strokePath {
                moveTo(4.5f, 7.0f)
                horizontalLineTo(8.5f)
                moveTo(12.5f, 7.0f)
                horizontalLineTo(19.5f)
                moveTo(4.5f, 12.0f)
                horizontalLineTo(13.5f)
                moveTo(17.5f, 12.0f)
                horizontalLineTo(19.5f)
                moveTo(4.5f, 17.0f)
                horizontalLineTo(7.5f)
                moveTo(11.5f, 17.0f)
                horizontalLineTo(19.5f)
            }
            strokePath {
                moveTo(10.5f, 5.2f)
                curveTo(11.5f, 5.2f, 12.3f, 6.0f, 12.3f, 7.0f)
                curveTo(12.3f, 8.0f, 11.5f, 8.8f, 10.5f, 8.8f)
                curveTo(9.5f, 8.8f, 8.7f, 8.0f, 8.7f, 7.0f)
                curveTo(8.7f, 6.0f, 9.5f, 5.2f, 10.5f, 5.2f)
                close()
                moveTo(15.5f, 10.2f)
                curveTo(16.5f, 10.2f, 17.3f, 11.0f, 17.3f, 12.0f)
                curveTo(17.3f, 13.0f, 16.5f, 13.8f, 15.5f, 13.8f)
                curveTo(14.5f, 13.8f, 13.7f, 13.0f, 13.7f, 12.0f)
                curveTo(13.7f, 11.0f, 14.5f, 10.2f, 15.5f, 10.2f)
                close()
                moveTo(9.5f, 15.2f)
                curveTo(10.5f, 15.2f, 11.3f, 16.0f, 11.3f, 17.0f)
                curveTo(11.3f, 18.0f, 10.5f, 18.8f, 9.5f, 18.8f)
                curveTo(8.5f, 18.8f, 7.7f, 18.0f, 7.7f, 17.0f)
                curveTo(7.7f, 16.0f, 8.5f, 15.2f, 9.5f, 15.2f)
                close()
            }
        }
    }

    val ChevronLeft: ImageVector by lazy {
        linearIcon("RuiChevronLeft") {
            strokePath {
                moveTo(14.5f, 6.5f)
                lineTo(9.0f, 12.0f)
                lineTo(14.5f, 17.5f)
            }
        }
    }

    /** 行程路线与足迹图标（起终点 + 曲线路径） */
    val TripRoute: ImageVector by lazy {
        linearIcon("RuiTripRoute") {
            strokePath {
                moveTo(6.4f, 4.4f)
                curveTo(7.5f, 4.4f, 8.4f, 5.3f, 8.4f, 6.4f)
                curveTo(8.4f, 7.5f, 7.5f, 8.4f, 6.4f, 8.4f)
                curveTo(5.3f, 8.4f, 4.4f, 7.5f, 4.4f, 6.4f)
                curveTo(4.4f, 5.3f, 5.3f, 4.4f, 6.4f, 4.4f)
                close()
                moveTo(17.6f, 15.6f)
                curveTo(18.7f, 15.6f, 19.6f, 16.5f, 19.6f, 17.6f)
                curveTo(19.6f, 18.7f, 18.7f, 19.6f, 17.6f, 19.6f)
                curveTo(16.5f, 19.6f, 15.6f, 18.7f, 15.6f, 17.6f)
                curveTo(15.6f, 16.5f, 16.5f, 15.6f, 17.6f, 15.6f)
                close()
            }
            strokePath {
                moveTo(8.5f, 6.4f)
                horizontalLineTo(13.6f)
                curveTo(15.6f, 6.4f, 17.0f, 7.7f, 17.0f, 9.4f)
                curveTo(17.0f, 11.1f, 15.6f, 12.2f, 13.6f, 12.2f)
                horizontalLineTo(10.4f)
                curveTo(8.4f, 12.2f, 7.0f, 13.4f, 7.0f, 15.1f)
                curveTo(7.0f, 16.7f, 8.4f, 17.6f, 10.4f, 17.6f)
                horizontalLineTo(15.5f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        linearIcon("RuiTrash") {
            strokePath {
                moveTo(4.8f, 6.8f)
                horizontalLineTo(19.2f)
                moveTo(9.4f, 6.8f)
                verticalLineTo(5.2f)
                curveTo(9.4f, 4.5f, 10.0f, 4.0f, 10.7f, 4.0f)
                horizontalLineTo(13.3f)
                curveTo(14.0f, 4.0f, 14.6f, 4.5f, 14.6f, 5.2f)
                verticalLineTo(6.8f)
                moveTo(6.6f, 6.8f)
                lineTo(7.4f, 18.2f)
                curveTo(7.5f, 19.2f, 8.3f, 20.0f, 9.3f, 20.0f)
                horizontalLineTo(14.7f)
                curveTo(15.7f, 20.0f, 16.5f, 19.2f, 16.6f, 18.2f)
                lineTo(17.4f, 6.8f)
                moveTo(10.2f, 10.6f)
                verticalLineTo(16.4f)
                moveTo(13.8f, 10.6f)
                verticalLineTo(16.4f)
            }
        }
    }
}
