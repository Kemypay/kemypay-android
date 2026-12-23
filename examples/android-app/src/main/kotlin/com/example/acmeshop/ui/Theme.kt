package com.example.acmeshop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF111827)
val Muted = Color(0xFF6B7280)
val Line = Color(0xFFE5E7EB)
val Success = Color(0xFF0F9D58)

private val colors = lightColorScheme(
    primary = Color(0xFF1A56DB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8EFFD),
    onPrimaryContainer = Color(0xFF0B2E7A),
    secondaryContainer = Color(0xFFEFF2F7),
    background = Color.White,
    surface = Color.White,
    surfaceVariant = Color(0xFFF6F7F9),
    onSurface = Ink,
    onSurfaceVariant = Muted,
    outline = Line,
    error = Color(0xFFC5221F),
)

private val typography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
)

/** Light mode by default. */
@Composable
fun AcmeTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, typography = typography, content = content)
