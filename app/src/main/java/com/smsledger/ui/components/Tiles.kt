package com.smsledger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Fastfood
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.smsledger.ui.model.Category
import com.smsledger.ui.model.Tx
import com.smsledger.ui.model.TxKind
import com.smsledger.ui.theme.LedgerTheme

/** An icon and the colour it is drawn in. */
data class Glyph(val icon: ImageVector, val tint: Color)

/**
 * iOS Settings style tile: a white glyph on a solid rounded square. Decorative, so it has no
 * description; the row's text carries the meaning.
 */
@Composable
fun SquareTile(glyph: Glyph, modifier: Modifier = Modifier, size: Dp = 30.dp) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.23f)).background(glyph.tint),
        contentAlignment = Alignment.Center,
    ) {
        Icon(glyph.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.62f))
    }
}

/** Ledger row tile: a tinted glyph on a soft round of the same colour. */
@Composable
fun RoundTile(glyph: Glyph, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier.size(size).clip(CircleShape).background(glyph.tint.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(glyph.icon, contentDescription = null, tint = glyph.tint, modifier = Modifier.size(size * 0.5f))
    }
}

// iOS system colours (the light-mode values read fine behind white glyphs in both modes).
private val Blue = Color(0xFF007AFF)
private val Green = Color(0xFF34C759)
private val Orange = Color(0xFFFF9500)
private val Red = Color(0xFFFF3B30)
private val Purple = Color(0xFFAF52DE)
private val Teal = Color(0xFF30B0C7)
private val Pink = Color(0xFFFF2D55)
private val Indigo = Color(0xFF5856D6)
private val Grey = Color(0xFF8E8E93)

/** The glyph for a ledger row: what the money was for, or what kind of money it was. */
@Composable
fun txGlyph(tx: Tx, category: Category?): Glyph {
    val c = LedgerTheme.colors
    return when {
        tx.excluded || tx.kind == TxKind.Lent -> Glyph(Icons.Outlined.Receipt, c.lent)
        tx.kind == TxKind.Income -> Glyph(Icons.Outlined.ArrowDownward, c.credit)
        tx.kind == TxKind.Transfer -> Glyph(Icons.Outlined.SwapHoriz, Blue)
        else -> categoryGlyph(category)
    }
}

/** Accounts in the by-account list. */
val AccountGlyph = Glyph(Icons.Outlined.AccountBalance, Color(0xFF007AFF))

/** Starter categories get their own glyph; a category the user made falls back to a neutral one. */
fun categoryGlyph(category: Category?): Glyph = when (category?.id) {
    "food" -> Glyph(Icons.Outlined.Fastfood, Orange)
    "groceries" -> Glyph(Icons.Outlined.LocalGroceryStore, Green)
    "travel" -> Glyph(Icons.Outlined.DirectionsCar, Blue)
    "shopping" -> Glyph(Icons.Outlined.ShoppingBag, Pink)
    "health" -> Glyph(Icons.Outlined.HealthAndSafety, Red)
    "fun" -> Glyph(Icons.Outlined.TheaterComedy, Purple)
    "bills" -> Glyph(Icons.Outlined.Bolt, Teal)
    "rent" -> Glyph(Icons.Outlined.Home, Indigo)
    "emi" -> Glyph(Icons.Outlined.AccountBalance, Indigo)
    else -> Glyph(if (category == null) Icons.Outlined.Payments else Icons.Outlined.Category, Grey)
}

/** The tile on a Settings row, picked from the row's title so call sites stay plain text. */
fun settingGlyph(title: String): Glyph = when {
    title.startsWith("Daily limit") -> Glyph(Icons.Outlined.Speed, Orange)
    title.startsWith("Categories") || title.startsWith("Included") -> Glyph(Icons.Outlined.Apps, Indigo)
    title.startsWith("Owed") -> Glyph(Icons.Outlined.Savings, Green)
    title.startsWith("Accounts") -> Glyph(Icons.Outlined.AccountBalance, Blue)
    title.startsWith("Learned") -> Glyph(Icons.Outlined.Info, Teal)
    title.startsWith("Home screen widget") -> Glyph(Icons.Outlined.Widgets, Purple)
    title.startsWith("Privacy") || title.startsWith("Stored") -> Glyph(Icons.Outlined.Lock, Blue)
    title.startsWith("Delete") -> Glyph(Icons.Outlined.DeleteForever, Red)
    title.startsWith("Last crash") -> Glyph(Icons.Outlined.Info, Grey)
    title.startsWith("Mode") || title.startsWith("Read") || title.contains("SMS") -> Glyph(Icons.Outlined.AddCircleOutline, Green)
    title.contains("otif") || title.contains("eminder") || title.contains("lert") -> Glyph(Icons.Outlined.Notifications, Red)
    title.contains("export", ignoreCase = true) -> Glyph(Icons.Outlined.FileDownload, Green)
    title.startsWith("Balances") -> Glyph(Icons.Outlined.TrendingUp, Teal)
    title.startsWith("Monthly budget") -> Glyph(Icons.Outlined.Savings, Orange)
    title.startsWith("Encrypted backup") -> Glyph(Icons.Outlined.Backup, Blue)
    title.startsWith("Restore") -> Glyph(Icons.Outlined.Restore, Indigo)
    title.contains("lock", ignoreCase = true) -> Glyph(Icons.Outlined.Fingerprint, Red)
    else -> Glyph(Icons.Outlined.Info, Grey)
}
