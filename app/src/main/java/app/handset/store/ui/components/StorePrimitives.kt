package app.handset.store.ui.components

import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import coil3.request.CachePolicy
import coil3.SingletonImageLoader
import android.net.ConnectivityManager
import android.content.Context
import coil3.transform.Transformation
import coil3.request.transformations
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.BitmapShader
import android.graphics.Bitmap
import app.handset.store.data.model.AppThemeStyle
import app.handset.store.ui.theme.LocalAppThemeStyle
import java.net.URLEncoder
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.handset.store.data.model.HandsetAppItem
import app.handset.store.engine.AppInstallProgress
import app.handset.store.ui.theme.HandsetColors
import app.handset.store.ui.theme.HandsetDimens
import app.handset.store.ui.theme.HandsetType
import app.handset.store.ui.theme.LocalHandsetSounds
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import java.util.Collections

private val deadImages: MutableSet<String> = Collections.synchronizedSet(HashSet())
private val PLAY_SIZE_TAIL = Regex("=[^/?#]+$")

/**
 * Rewrites remote icon URLs to request lightweight 256px WebP thumbnails where supported.
 */
fun optimizedImageUrl(url: String?, width: Int? = 256, height: Int? = 256): String {
    if (url.isNullOrBlank()) return ""
    if (url.startsWith("data:") || url.startsWith("file:") || url.startsWith("/")) return url
    if ("googleusercontent.com" in url || "ggpht.com" in url) {
        val base = if (PLAY_SIZE_TAIL.containsMatchIn(url)) url.replace(PLAY_SIZE_TAIL, "") else url
        val dims = listOfNotNull(width?.let { "w$it" }, height?.let { "h$it" }).ifEmpty { listOf("w256", "h256") }
        return "$base=${dims.joinToString("-")}-rw"
    }
    val q = when {
        width != null && width <= 256 -> 68
        width != null && width <= 600 -> 78
        else -> 82
    }
    return buildString {
        append("https://wsrv.nl/?url=${URLEncoder.encode(url, "UTF-8")}&output=webp&q=$q&l=1&maxage=31d&n=-1")
        width?.let { append("&w=$it") }
        height?.let { append("&h=$it") }
    }
}

/**
 * Where a logo is fetched from, in the order to try. The file's own address is far quicker than the
 * resizing proxy, which is kept for SVG and as a fallback. Play pictures are resized by Google itself.
 */
fun iconSources(url: String): List<String> {
    val proxied = optimizedImageUrl(url, 256, 256)
    val viaProxy = url.substringBefore('?').endsWith(".svg", true) || "googleusercontent.com" in url || "ggpht.com" in url
    return (if (viaProxy) listOf(proxied, url) else listOf(url, proxied)).distinct()
}

/** Puts logos on disk before they scroll into view. Skipped on metered connections. */
suspend fun prefetchIcons(context: Context, urls: List<String>) = withContext(Dispatchers.IO) {
    if (context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false) return@withContext
    val loader = SingletonImageLoader.get(context)
    val gate = Semaphore(6)
    urls.filter { it.startsWith("http") }.distinct().forEach { url ->
        val source = iconSources(url).first()
        if (loader.diskCache?.openSnapshot(source)?.use { true } == true) return@forEach
        gate.acquire()
        launch {
            try {
                loader.execute(
                    ImageRequest.Builder(context).data(source).size(256, 256).memoryCachePolicy(CachePolicy.DISABLED).build(),
                )
            } finally {
                gate.release()
            }
        }
    }
}

/** A picture that fills its whole square gets soft corners. One with a shape of its own is left as it is. */
private object SoftSquares : Transformation() {
    override val cacheKey = "soft-squares"

    override suspend fun transform(input: Bitmap, size: coil3.size.Size): Bitmap {
        val right = input.width - 1
        val bottom = input.height - 1
        val square = listOf(0 to 0, right to 0, 0 to bottom, right to bottom)
            .all { (x, y) -> android.graphics.Color.alpha(input.getPixel(x, y)) > 250 }
        if (!square) return input
        val output = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        val radius = minOf(input.width, input.height) * 0.22f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(input, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        android.graphics.Canvas(output)
            .drawRoundRect(0f, 0f, input.width.toFloat(), input.height.toFloat(), radius, radius, paint)
        return output
    }
}

/** An app's logo in its own shape, with nothing drawn around it. */
@Composable
fun FastRemoteIcon(
    url: String,
    name: String,
    iconSize: Dp,
    fallbackTextColor: Color = HandsetColors.SignalOrange,
) {
    val sources = remember(url) { if (url.isBlank() || url in deadImages) emptyList() else iconSources(url) }
    var stage by remember(url) { mutableIntStateOf(0) }
    var loaded by remember(url) { mutableStateOf(false) }
    val ctx = LocalContext.current
    val soft = RoundedCornerShape(iconSize * 0.22f)

    if (stage < sources.size) {
        // Shared 256px cache key so list, carousel, and detail screens reuse decoded icons
        val req = remember(ctx, url, stage) {
            ImageRequest.Builder(ctx)
                .data(sources[stage])
                .size(256, 256)
                .precision(Precision.INEXACT)
                .transformations(SoftSquares)
                .build()
        }
        AsyncImage(
            model = req,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            // The tile only stands in while the logo loads.
            modifier = Modifier
                .size(iconSize)
                .then(if (loaded) Modifier else Modifier.clip(soft).background(HandsetColors.BgWell)),
            onSuccess = { loaded = true },
            onError = {
                if (stage + 1 >= sources.size) deadImages += url
                stage++
            },
        )
    } else {
        Box(Modifier.size(iconSize).clip(soft).background(HandsetColors.BgElevated), contentAlignment = Alignment.Center) {
            MonogramGlyph(name = name, color = fallbackTextColor)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppIconWell(
    app: HandsetAppItem,
    sizeDp: Int = 44,
    sharedKey: String? = null,
    isSharedTarget: Boolean = false,
    progress: AppInstallProgress? = null,
) {
    val activeDl = progress?.isActiveDownload == true || progress is AppInstallProgress.Installing
    val calm = LocalReducedMotion.current
    var everDl by remember(app.id) { mutableStateOf(activeDl) }
    if (activeDl && !everDl) everDl = true

    val inset = if (calm || !everDl) {
        if (activeDl) (sizeDp * 0.16f).dp else 0.dp
    } else {
        animateDpAsState(
            targetValue = if (activeDl) (sizeDp * 0.16f).dp else 0.dp,
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "iconInset",
        ).value
    }
    Box(
        modifier = Modifier
            .sharedAppIcon(sharedKey, isTarget = isSharedTarget)
            .size(sizeDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        FastRemoteIcon(url = app.iconUrl, name = app.name, iconSize = (sizeDp.dp - inset * 2).coerceAtLeast(16.dp))
        if (activeDl) {
            val rawFrac = when (progress) {
                is AppInstallProgress.Downloading -> if (progress.totalBytes > 0L) progress.fraction else 0f
                is AppInstallProgress.VerifyingSignature -> 0.92f
                is AppInstallProgress.Installing -> 0.98f
                else -> 0f
            }
            val animFrac by animateFloatAsState(
                targetValue = rawFrac.coerceIn(0f, 1f),
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                label = "iconWavyRing",
            )
            if (rawFrac <= 0f) {
                CircularWavyProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    color = HandsetColors.SignalOrange,
                    trackColor = HandsetColors.BorderHairline,
                )
            } else {
                CircularWavyProgressIndicator(
                    progress = { animFrac },
                    modifier = Modifier.fillMaxSize(),
                    color = HandsetColors.SignalOrange,
                    trackColor = HandsetColors.BorderHairline,
                )
            }
        }
    }
}

@Composable
private fun MonogramGlyph(name: String, color: Color = HandsetColors.SignalOrange) {
    Text(
        text = name.take(1).uppercase(),
        style = HandsetType.CardTitle,
        color = color,
    )
}

@Composable
fun HorizontalHairline(color: Color = HandsetColors.BorderHairline) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(color),
    )
}

@Composable
fun GlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 38.dp,
    badgeCount: Int = 0,
    content: @Composable BoxScope.() -> Unit,
) {
    IosLiquidGlassCircleButton(
        onClick = onClick,
        modifier = modifier,
        size = sizeDp,
        badgeCount = badgeCount,
        content = content,
    )
}

@Composable
fun LargeScreenHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = if (LocalAppThemeStyle.current == AppThemeStyle.MATERIAL) {
                    MaterialTheme.typography.headlineMedium
                } else {
                    HandsetType.HeroTotal.copy(
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp,
                )
                },
                color = HandsetColors.InkPrimary,
                maxLines = 1,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = HandsetType.BodySmall.copy(fontSize = 13.5.sp),
                    color = HandsetColors.InkSecondary,
                    maxLines = 1,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}
