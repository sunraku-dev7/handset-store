package app.handset.store.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** Material 3 Expressive navigation bar; the chosen icon springs up. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> MaterialTabBar(tabs: List<GlassNavTabSpec<T>>, selected: T, onSelect: (T) -> Unit) {
    val calm = LocalReducedMotion.current
    ShortNavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        tabs.forEach { tab ->
            val active = tab.value == selected
            val scale by animateFloatAsState(
                targetValue = if (active && !calm) 1.18f else 1f,
                animationSpec = spring(dampingRatio = 0.4f, stiffness = 450f),
                label = "navIcon",
            )
            ShortNavigationBarItem(
                selected = active,
                onClick = { onSelect(tab.value) },
                icon = {
                    BadgedBox(badge = { if (tab.badgeCount > 0) Badge { Text(tab.badgeCount.coerceAtMost(99).toString()) } }) {
                        Icon(
                            tab.icon,
                            contentDescription = null,
                            modifier = Modifier.graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            },
                        )
                    }
                },
                label = { Text(tab.label, maxLines = 1) },
            )
        }
    }
}
