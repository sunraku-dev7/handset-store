package app.handset.store.ui.scanner

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import app.handset.store.data.remote.HandsetApi
import app.handset.store.ui.screens.SavedSoFar
import app.handset.store.ui.theme.CanvasTypefaces
import app.handset.store.ui.theme.HandsetColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the swaps on this phone save, as a picture to send to friends. */
object SavingsPicture {
    private const val W = 1080
    private const val H = 1350
    private const val PAD = 90f
    private const val QR = 260

    suspend fun share(context: Context, saved: SavedSoFar) {
        val uri = withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, "exports").apply { mkdirs() }
            // One file, so they do not pile up.
            val file = File(folder, "handset_savings.png")
            file.outputStream().use { render(context, saved).compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val words = (listOf("With Handset Store:") + saved.lines() + listOfNotNull(HandsetApi.aboutLink.takeIf { HandsetApi.configured })).joinToString("\n")
        val send = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, words)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Without this the share sheet may not show the picture.
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, "Share"))
    }

    private fun render(context: Context, saved: SavedSoFar): Bitmap {
        val picture = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        canvas.drawColor(HandsetColors.wideTile(HandsetColors.TileGreen).toArgb())
        val bold = CanvasTypefaces.displayBold(context)
        fun paint(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = HandsetColors.OnTile.toArgb()
            typeface = bold
            textSize = size
        }

        /** Draws one line at [y], smaller when it would not fit. */
        fun line(text: String, y: Float, size: Float, room: Float = W - 2 * PAD) {
            val ink = paint(size)
            val wide = ink.measureText(text)
            if (wide > room) ink.textSize = size * room / wide
            canvas.drawText(text, PAD, y, ink)
        }

        line("Handset Store", 150f, 44f)
        val rest = if (saved.worth > 0) {
            line("My free apps save me", 360f, 60f)
            line(saved.money, 560f, 190f)
            line("every year", 660f, 60f)
            saved.lines().drop(1)
        } else {
            line(saved.lines().first(), 480f, 90f)
            saved.lines().drop(1)
        }
        rest.forEachIndexed { index, text -> line(text, 800f + index * 80f, 52f) }

        if (HandsetApi.configured) QrGenerator.createThermalQrBitmap(HandsetApi.aboutLink, QR)?.let { code ->
            val top = H - PAD - QR
            val box = RectF(PAD, top, PAD + QR, top + QR)
            canvas.drawBitmap(code, null, box, null)
            val left = PAD + QR + 50f
            canvas.drawText("Scan to see which", left, top + 110f, paint(48f))
            canvas.drawText("free apps you can use", left, top + 172f, paint(48f))
        }
        return picture
    }
}
