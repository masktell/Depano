package depano.commun

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Couleurs du logo. */
@Composable
fun ThemeDepano(contenu: @Composable () -> Unit) = MaterialTheme(
    darkColorScheme(
        primary = Color(0xFF43D9E8), onPrimary = Color(0xFF0E1728), secondary = Color(0xFF6FE3A5), onSecondary = Color(0xFF0E1728),
        secondaryContainer = Color(0xFF17344A), onSecondaryContainer = Color(0xFFDCE8F7),
        background = Color(0xFF0E1728), onBackground = Color(0xFFDCE8F7), surface = Color(0xFF0E1728), onSurface = Color(0xFFDCE8F7),
        surfaceContainer = Color(0xFF16233A), surfaceContainerHigh = Color(0xFF16233A), onSurfaceVariant = Color(0xFFA9BCD0),
        outline = Color(0xFF1C7F93), outlineVariant = Color(0xFF1C3A50), error = Color(0xFFFF9C92),
    ),
    content = contenu,
)
