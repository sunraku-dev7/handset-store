package app.handset.store.ui.components

import app.handset.store.data.repo.CatalogRepository
import app.handset.store.R
import app.handset.store.BuildConfig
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
import androidx.compose.animation.core.snap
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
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

private fun isGooglePicture(url: String) = "googleusercontent.com" in url || "ggpht.com" in url

/** The same picture at the size it is shown. Google resizes its own pictures and wsrv.nl does the rest. */
fun pictureAt(url: String?, width: Int?, height: Int?): String {
    val link = url.orEmpty()
    if (!link.startsWith("http")) return link
    if (isGooglePicture(link)) {
        // What follows the last "=" is the size asked for before.
        val size = listOfNotNull(width?.let { "w$it" }, height?.let { "h$it" }, "rw")
        return link.substringBeforeLast('=') + "=" + size.joinToString("-")
    }
    val query = mutableMapOf("url" to link, "output" to "webp", "q" to "75", "maxage" to "31d", "n" to "-1", "l" to "1")
    width?.let { query["w"] = "$it" }
    height?.let { query["h"] = "$it" }
    return query.entries.joinToString("&", "https://wsrv.nl/?") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
}

/**
 * Where a logo is fetched from, in the order to try. The file's own address is far quicker than the
 * resizing proxy, which is kept for SVG and as a fallback. Play pictures are resized by Google itself.
 */
fun iconSources(url: String): List<String> {
    // The store's own logo ships inside it, so it never depends on what the repository serves.
    if (url.endsWith("/${CatalogRepository.HANDSET_STORE_REPO}/main/fastlane/metadata/android/en-US/images/icon.png")) {
        return listOf("android.resource://${BuildConfig.APPLICATION_ID}/${R.drawable.ic_launcher_handset}")
    }
    val proxied = pictureAt(url, 256, 256)
    val viaProxy = url.substringBefore('?').endsWith(".svg", true) || isGooglePicture(url)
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

// The main colour of each logo seen since the app started, by its address.
private val iconColors = mutableStateMapOf<String, Color>()

/** The colour a logo is remembered by: its pixels counted by how vivid they are. Null for a grey one. */
private fun mainColor(logo: Bitmap): Color? {
    var red = 0f
    var green = 0f
    var blue = 0f
    var weight = 0f
    val hsv = FloatArray(3)
    for (row in 0 until 16) for (column in 0 until 16) {
        val pixel = logo.getPixel(column * (logo.width - 1) / 15, row * (logo.height - 1) / 15)
        if (android.graphics.Color.alpha(pixel) < 128) continue
        android.graphics.Color.colorToHSV(pixel, hsv)
        val counts = hsv[1] * hsv[2]
        red += android.graphics.Color.red(pixel) * counts
        green += android.graphics.Color.green(pixel) * counts
        blue += android.graphics.Color.blue(pixel) * counts
        weight += counts
    }
    // Less than this over 256 pixels is a grey logo with a coloured speck.
    if (weight < 8f) return null
    return Color(red / weight / 255f, green / weight / 255f, blue / weight / 255f)
}

/** Light in the colour of an app's logo, around where the logo is. It fades out by itself, so a page needs no edge for it. */
fun Modifier.iconGlow(url: String, strength: Float = 1f): Modifier = drawBehind {
    val color = iconColors[url] ?: return@drawBehind
    val alpha = (if (HandsetColors.isLight) 0.16f else 0.26f) * strength
    val center = Offset(size.width * 0.2f, size.height * 0.2f)
    val radius = size.width * 0.8f
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = alpha.coerceAtMost(0.6f)), Color.Transparent), center, radius), radius, center)
}

/** A picture that fills its whole square gets soft corners. One with a shape of its own is left as it is. */
private class SoftSquares(private val url: String) : Transformation() {
    override val cacheKey = "soft-squares"

    override suspend fun transform(input: Bitmap, size: coil3.size.Size): Bitmap {
        if (url !in iconColors) mainColor(input)?.let { iconColors[url] = it }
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
                .transformations(SoftSquares(url))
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
    val busy = progress?.isActiveDownload == true || progress is AppInstallProgress.Installing
    val stillness = if (LocalReducedMotion.current) snap<Float>() else MaterialTheme.motionScheme.fastSpatialSpec()
    val scale by animateFloatAsState(if (busy) ICON_SCALE_IN_RING else 1f, stillness, label = "iconScale")
    Box(
        modifier = Modifier
            .sharedAppIcon(sharedKey, isTarget = isSharedTarget)
            .size(sizeDp.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Scaled when drawn, so the picture is not measured or loaded again while it moves.
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
            FastRemoteIcon(url = app.iconUrl, name = app.name, iconSize = sizeDp.dp)
        }
        if (busy) DownloadRing(progress)
    }
}

private const val ICON_SCALE_IN_RING = 0.68f

/** Turns without an end while the size is unknown, and fills up once it is. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadRing(progress: AppInstallProgress?) {
    val done = when (progress) {
        is AppInstallProgress.Downloading -> progress.fraction.takeIf { progress.totalBytes > 0L } ?: 0f
        is AppInstallProgress.VerifyingSignature -> 0.92f
        is AppInstallProgress.Installing -> 0.98f
        else -> 0f
    }
    val shown by animateFloatAsState(done.coerceIn(0f, 1f), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "downloadRing")
    val whole = Modifier.fillMaxSize()
    val (ink, track) = HandsetColors.SignalOrange to HandsetColors.BorderHairline
    if (done > 0f) {
        CircularWavyProgressIndicator({ shown }, whole, color = ink, trackColor = track)
    } else {
        CircularWavyProgressIndicator(whole, color = ink, trackColor = track)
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
