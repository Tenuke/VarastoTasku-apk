package fi.varastotasku

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File

/** A4-luettelo. Teksti jatkuu tarvittaessa seuraavalle sivulle ilman katkaisua. Kutsu IO-jonossa. */
class InventoryPdf(private val context: Context) {
    fun write(file: File,inventory: Inventory,boxIds: List<String>,includePhotos: Boolean) {
        val blocks = PdfContents.create(inventory,boxIds,includePhotos)
        val document = PdfDocument()
        var page: PdfDocument.Page? = null
        var number = 0
        var heading = "VarastoTasku - sisältöluettelo"
        var y = 0f
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(30,48,43); textSize = 11f }
        fun newPage() {
            page?.let(document::finishPage)
            number++
            page = document.startPage(PdfDocument.PageInfo.Builder(595,842,number).create())
            val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30,48,43); textSize = 10f; typeface = Typeface.DEFAULT
            }
            val header = android.text.TextUtils.ellipsize(heading.replace('\n',' '),headerPaint,523f,android.text.TextUtils.TruncateAt.END).toString()
            page!!.canvas.drawText(header,36f,30f,headerPaint)
            page!!.canvas.drawText("Sivu $number",36f,818f,headerPaint)
            y = 58f
        }
        fun text(value: String,size: Float = 11f,bold: Boolean = false) {
            paint.textSize = size
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val layout = StaticLayout.Builder.obtain(value,0,value.length,paint,523)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setLineSpacing(3f,1f).build()
            for (line in 0 until layout.lineCount) {
                val top = layout.getLineTop(line)
                val bottom = layout.getLineBottom(line)
                val height = (bottom-top).toFloat()
                if (y + height > 794f) {
                    newPage()
                    // Sivun ylä- ja alatunniste eivät saa muuttaa tekstin tyyliä.
                    paint.textSize = size; paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                }
                val canvas = page!!.canvas
                canvas.save(); canvas.clipRect(36f,y,559f,y+height)
                canvas.translate(36f,y-top); layout.draw(canvas); canvas.restore()
                y += height
            }
            y += 6f
        }
        fun photo(uri: String) {
            if (!includePhotos || uri.isBlank()) return
            val bitmap = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,Uri.parse(uri))) { decoder,info,_ ->
                    val ratio = minOf(1f,360f/maxOf(info.size.width,info.size.height))
                    decoder.setTargetSize(maxOf(1,(info.size.width*ratio).toInt()),maxOf(1,(info.size.height*ratio).toInt()))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
            if (bitmap == null) { text("Kuva ei ole käytettävissä",10f); return }
            try {
                val ratio = minOf(160f/bitmap.width,110f/bitmap.height)
                val width = bitmap.width*ratio; val height = bitmap.height*ratio
                if (y+height > 794f) newPage()
                page!!.canvas.drawBitmap(bitmap,null,RectF(36f,y,36f+width,y+height),Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                y += height+10f
            } finally { bitmap.recycle() }
        }
        try {
            blocks.forEach { block ->
                when (block) {
                    is PdfBlock.BoxStart -> { heading = "VarastoTasku - ${block.name}"; newPage() }
                    is PdfBlock.Text -> {
                        if (block.bold && y+50 > 794f) newPage()
                        text(block.value,block.size,block.bold)
                    }
                    is PdfBlock.Photo -> photo(block.uri)
                    PdfBlock.Space -> y += 10f
                }
            }
            page?.let(document::finishPage); page = null
            file.outputStream().use { document.writeTo(it) }
        } finally {
            page?.let { runCatching { document.finishPage(it) } }
            document.close()
        }
    }
}
