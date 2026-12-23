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

val SmsBadgeBg = Color(0xFFE0ECFF)
val SmsBadgeText = Color(0xFF1D4ED8)
val GmailBadgeBg = Color(0xFFFCE7E7)
val GmailBadgeText = Color(0xFFB91C1C)
val MatchedBadgeBg = Color(0xFFEDE9FE)
val MatchedBadgeText = Color(0xFF5B21B6)
val SyncOkBg = Color(0xFFDCFCE7)
val SyncOkText = Color(0xFF15803D)
val SyncWarnBg = Color(0xFFFEF3C7)
val SyncWarnText = Color(0xFFB45309)
val UncategorizedTint = Color(0xFF8B7E74)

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
    val icon: ImageVector,
)

fun categoryDisplayLabel(category: String): String =
    if (category.trim().equals("Entertainment", ignoreCase = true)) "Fun" else category

fun categoryVisual(category: String): CategoryVisual = when (category.trim().lowercase()) {
    "food" -> CategoryVisual(Color(0xFFD97706), AppIcons.Food)
    "shopping" -> CategoryVisual(Color(0xFF6366F1), AppIcons.Shopping)
    "transport" -> CategoryVisual(Color(0xFF0284C7), AppIcons.Transport)
    "bills" -> CategoryVisual(Color(0xFF059669), AppIcons.Bills)
    "groceries" -> CategoryVisual(Color(0xFF65A30D), AppIcons.Groceries)
    "health" -> CategoryVisual(Color(0xFFDB2777), AppIcons.Health)
    "entertainment" -> CategoryVisual(Color(0xFF7C3AED), AppIcons.Entertainment)
    "other", "uncategorized" -> CategoryVisual(UncategorizedTint, AppIcons.Tag)
    else -> CategoryVisual(UncategorizedTint, AppIcons.Tag)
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

    val Food: ImageVector by lazy {
        strokeIcon("Food") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Fork
                moveTo(6f, 3f)
                lineTo(6f, 9f)
                moveTo(9f, 3f)
                lineTo(9f, 9f)
                moveTo(12f, 3f)
                lineTo(12f, 9f)
                moveTo(6f, 9f)
                quadTo(6f, 12f, 9f, 12f)
                quadTo(12f, 12f, 12f, 9f)
                moveTo(9f, 12f)
                lineTo(9f, 21f)
                // Knife
                moveTo(17f, 21f)
                lineTo(17f, 3f)
                quadTo(20.5f, 5f, 20.5f, 11f)
                lineTo(17f, 11f)
            }
        }
    }

    val Shopping: ImageVector by lazy {
        strokeIcon("Shopping") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6f, 8f)
                lineTo(18f, 8f)
                lineTo(19f, 20f)
                quadTo(19f, 21f, 18f, 21f)
                lineTo(6f, 21f)
                quadTo(5f, 21f, 5f, 20f)
                close()
                moveTo(9f, 8f)
                lineTo(9f, 6f)
                arcTo(3f, 3f, 0f, isMoreThanHalf = false, isPositiveArc = true, 15f, 6f)
                lineTo(15f, 8f)
            }
        }
    }

    val Transport: ImageVector by lazy {
        strokeIcon("Transport") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 11f)
                lineTo(7f, 6f)
                quadTo(7.5f, 5f, 8.8f, 5f)
                lineTo(15.2f, 5f)
                quadTo(16.5f, 5f, 17f, 6f)
                lineTo(19f, 11f)
                moveTo(4f, 11f)
                lineTo(20f, 11f)
                quadTo(21f, 11f, 21f, 12.2f)
                lineTo(21f, 16f)
                quadTo(21f, 17f, 20f, 17f)
                lineTo(4f, 17f)
                quadTo(3f, 17f, 3f, 16f)
                lineTo(3f, 12.2f)
                quadTo(3f, 11f, 4f, 11f)
                close()
                moveTo(6.5f, 17f)
                lineTo(6.5f, 19.5f)
                moveTo(17.5f, 17f)
                lineTo(17.5f, 19.5f)
                moveTo(7f, 14f)
                lineTo(8.5f, 14f)
                moveTo(15.5f, 14f)
                lineTo(17f, 14f)
            }
        }
    }

    val Bills: ImageVector by lazy {
        strokeIcon("Bills") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6f, 3f)
                lineTo(18f, 3f)
                quadTo(19f, 3f, 19f, 4f)
                lineTo(19f, 20f)
                lineTo(16f, 18.5f)
                lineTo(13.5f, 20f)
                lineTo(10.5f, 18.5f)
                lineTo(8f, 20f)
                lineTo(5f, 18.5f)
                lineTo(5f, 4f)
                quadTo(5f, 3f, 6f, 3f)
                close()
                moveTo(9f, 8f)
                lineTo(15f, 8f)
                moveTo(9f, 12f)
                lineTo(15f, 12f)
                moveTo(9f, 15.5f)
                lineTo(12.5f, 15.5f)
            }
        }
    }

    val Groceries: ImageVector by lazy {
        strokeIcon("Groceries") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3f, 4f)
                lineTo(5.5f, 4f)
                lineTo(8f, 15f)
                lineTo(18f, 15f)
                lineTo(20f, 7f)
                lineTo(6.2f, 7f)
                moveTo(9.5f, 19f)
                arcTo(1f, 1f, 0f, isMoreThanHalf = true, isPositiveArc = false, 9.5f, 18.99f)
                moveTo(16.5f, 19f)
                arcTo(1f, 1f, 0f, isMoreThanHalf = true, isPositiveArc = false, 16.5f, 18.99f)
            }
        }
    }

    val Health: ImageVector by lazy {
        strokeIcon("Health") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 20f)
                curveTo(12f, 20f, 4f, 15f, 4f, 9f)
                arcTo(4.2f, 4.2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 12f, 7f)
                arcTo(4.2f, 4.2f, 0f, isMoreThanHalf = false, isPositiveArc = true, 20f, 9f)
                curveTo(20f, 15f, 12f, 20f, 12f, 20f)
                close()
                moveTo(12f, 9.5f)
                lineTo(12f, 14.5f)
                moveTo(9.5f, 12f)
                lineTo(14.5f, 12f)
            }
        }
    }

    val Entertainment: ImageVector by lazy {
        strokeIcon("Entertainment") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3f, 8f)
                quadTo(3f, 6f, 5f, 6f)
                lineTo(19f, 6f)
                quadTo(21f, 6f, 21f, 8f)
                lineTo(21f, 10f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 21f, 14f)
                lineTo(21f, 16f)
                quadTo(21f, 18f, 19f, 18f)
                lineTo(5f, 18f)
                quadTo(3f, 18f, 3f, 16f)
                lineTo(3f, 14f)
                arcTo(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = false, 3f, 10f)
                close()
                moveTo(10f, 10f)
                lineTo(10f, 14f)
                moveTo(14f, 10f)
                lineTo(14f, 14f)
            }
        }
    }

    val Tag: ImageVector by lazy {
        strokeIcon("Tag") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(20.5f, 13.5f)
                lineTo(13.5f, 20.5f)
                quadTo(12f, 22f, 10.5f, 20.5f)
                lineTo(4f, 14f)
                lineTo(4f, 5f)
                quadTo(4f, 4f, 5f, 4f)
                lineTo(14f, 4f)
                lineTo(20.5f, 10.5f)
                quadTo(22f, 12f, 20.5f, 13.5f)
                close()
                moveTo(8.5f, 8.5f)
                lineTo(8.6f, 8.6f)
            }
        }
    }

    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(11f, 4f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = true, isPositiveArc = false, 11f, 18f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = true, isPositiveArc = false, 11f, 4f)
                moveTo(16.2f, 16.2f)
                lineTo(20.5f, 20.5f)
            }
        }
    }

    val Calendar: ImageVector by lazy {
        strokeIcon("Calendar") {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5f, 6f)
                lineTo(19f, 6f)
                quadTo(20.5f, 6f, 20.5f, 7.5f)
                lineTo(20.5f, 19f)
                quadTo(20.5f, 20.5f, 19f, 20.5f)
                lineTo(5f, 20.5f)
                quadTo(3.5f, 20.5f, 3.5f, 19f)
                lineTo(3.5f, 7.5f)
                quadTo(3.5f, 6f, 5f, 6f)
                close()
                moveTo(3.5f, 10.5f)
                lineTo(20.5f, 10.5f)
                moveTo(8f, 3.5f)
                lineTo(8f, 7f)
                moveTo(16f, 3.5f)
                lineTo(16f, 7f)
            }
        }
    }
}
