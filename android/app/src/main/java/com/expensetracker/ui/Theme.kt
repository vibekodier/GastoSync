package com.expensetracker.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

// Warm Paper Minimal palette
val PaperBg = Color(0xFFFAF7F2)
val PaperSurface = Color(0xFFFFFFFF)
val PaperSurfaceAlt = Color(0xFFF3EDE4)
val PaperBorder = Color(0xFFE7E0D5)
val PaperInk = Color(0xFF1C1917)
val PaperInkSoft = Color(0xFF292524)
val PaperMuted = Color(0xFF78716C)
val PaperHint = Color(0xFFA8A29E)
val PaperDisabled = Color(0xFFD6CFC2)

val Terracotta = Color(0xFFC2410C)
val TerracottaSoft = Color(0xFFFFEDD5)
val TerracottaText = Color(0xFF9A3412)
val TerracottaLight = Color(0xFFFDBA74)

val DangerRed = Color(0xFFB91C1C)
val DangerSoft = Color(0xFFFEE2E2)
val LiveGreen = Color(0xFF10B981)
val AmberWarn = Color(0xFFD97706)

private val WarmPaperColorScheme = lightColorScheme(
    primary = Terracotta,
    onPrimary = Color.White,
    primaryContainer = TerracottaSoft,
    onPrimaryContainer = TerracottaText,
    secondary = PaperInk,
    onSecondary = PaperBg,
    secondaryContainer = PaperSurfaceAlt,
    onSecondaryContainer = PaperInk,
    background = PaperBg,
    onBackground = PaperInk,
    surface = PaperSurface,
    onSurface = PaperInk,
    surfaceVariant = PaperSurfaceAlt,
    onSurfaceVariant = PaperMuted,
    outline = PaperBorder,
    outlineVariant = PaperBorder,
    error = DangerRed,
    onError = Color.White,
    errorContainer = DangerSoft,
    onErrorContainer = DangerRed,
)

@Composable
fun ExpenseTrackerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = WarmPaperColorScheme,
        content = content,
    )
}

data class CategoryVisual(
    val color: Color,
    val monogram: String,
)

fun categoryVisual(category: String): CategoryVisual = when (category.trim().lowercase()) {
    "food" -> CategoryVisual(Color(0xFFD97706), "FD")
    "shopping" -> CategoryVisual(Color(0xFF6366F1), "SH")
    "transport" -> CategoryVisual(Color(0xFF0284C7), "TR")
    "bills" -> CategoryVisual(Color(0xFF059669), "BL")
    "groceries" -> CategoryVisual(Color(0xFF65A30D), "GR")
    "health" -> CategoryVisual(Color(0xFFDB2777), "HL")
    "entertainment" -> CategoryVisual(Color(0xFF7C3AED), "EN")
    "other", "uncategorized" -> CategoryVisual(PaperMuted, "OT")
    else -> {
        val letters = category.trim().filter { it.isLetterOrDigit() }.take(2).uppercase()
        CategoryVisual(PaperMuted, letters.ifEmpty { "OT" })
    }
}

private fun strokeIcon(
    name: String,
    block: ImageVector.Builder.() -> Unit,
): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply(block).build()

object AppIcons {
    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 5f)
                lineTo(12f, 19f)
                moveTo(5f, 12f)
                lineTo(19f, 12f)
            }
        }
    }

    val Inbox: ImageVector by lazy {
        strokeIcon("Inbox") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(20f, 13f)
                lineTo(20f, 6f)
                quadTo(20f, 4f, 18f, 4f)
                lineTo(6f, 4f)
                quadTo(4f, 4f, 4f, 6f)
                lineTo(4f, 13f)
                moveTo(20f, 13f)
                lineTo(20f, 18f)
                quadTo(20f, 20f, 18f, 20f)
                lineTo(6f, 20f)
                quadTo(4f, 20f, 4f, 18f)
                lineTo(4f, 13f)
                moveTo(4f, 13f)
                lineTo(8.5f, 13f)
                lineTo(10f, 15.5f)
                lineTo(14f, 15.5f)
                lineTo(15.5f, 13f)
                lineTo(20f, 13f)
            }
        }
    }

    val PieChart: ImageVector by lazy {
        strokeIcon("PieChart") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                verticalLineTo(12f)
                horizontalLineTo(21f)
                moveTo(20.49f, 15f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, 9f, 3.51f)
            }
        }
    }

    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.4f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 12.5f)
                lineTo(9.5f, 17f)
                lineTo(19f, 7f)
            }
        }
    }

    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6f, 6f)
                lineTo(18f, 18f)
                moveTo(18f, 6f)
                lineTo(6f, 18f)
            }
        }
    }

    val ChevronLeft: ImageVector by lazy {
        strokeIcon("ChevronLeft") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.4f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(15f, 6f)
                lineTo(9f, 12f)
                lineTo(15f, 18f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.4f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9f, 6f)
                lineTo(15f, 12f)
                lineTo(9f, 18f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(20f, 11f)
                arcTo(8f, 8f, 0f, isMoreThanHalf = true, isPositiveArc = false, 18f, 16.3f)
                moveTo(20f, 4f)
                lineTo(20f, 11f)
                lineTo(13f, 11f)
            }
        }
    }
}
