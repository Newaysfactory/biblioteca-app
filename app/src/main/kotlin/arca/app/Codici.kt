package arca.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import arca.core.Isbn
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlin.math.max
import kotlin.math.sqrt

private fun lettore(): BarcodeScanner = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13).build())

/** Inquadratura dal vivo: avvisa quando legge lo stesso ISBN in due immagini di fila, e continua con il successivo. */
class LettoreDalVivo(private val trovato: (String) -> Unit) : ImageAnalysis.Analyzer, AutoCloseable {
    private val lettore = lettore()
    private var ultimo: String? = null
    private var annunciato: String? = null
    private var visto = 0L
    private var finito = false

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(immagine: ImageProxy) {
        val media = immagine.image
        if (finito || media == null) return immagine.close()
        lettore.process(InputImage.fromMediaImage(media, immagine.imageInfo.rotationDegrees))
            .addOnSuccessListener { codici ->
                val letti = codici.mapNotNull { c -> c.rawValue?.let(Isbn::normalizza) }
                if (!finito) valuta(letti)
            }
            .addOnCompleteListener { immagine.close() }
    }

    private fun valuta(isbn: List<String>) {
        val ora = SystemClock.elapsedRealtime()
        // Lo stesso libro ancora davanti alla fotocamera non si annuncia di nuovo, finché non viene tolto.
        if (annunciato in isbn) visto = ora else if (ora - visto > 2000) annunciato = null
        val nuovo = isbn.firstOrNull { it != annunciato } ?: return
        if (nuovo == ultimo) {
            annunciato = nuovo
            visto = ora
            trovato(nuovo)
        }
        ultimo = nuovo
    }

    override fun close() {
        finito = true
        lettore.close()
    }
}

class CodiceLetto(val isbn: String, val dove: RectF)
class FotoLetta(val immagine: Bitmap, val codici: List<CodiceLetto>)

object LettoreFoto {
    private const val PIXEL_MASSIMI = 16_000_000.0

    /** Legge la foto intera e poi a riquadri sovrapposti, dove i codici piccoli risultano più grandi. */
    fun leggi(contesto: Context, uri: Uri): FotoLetta {
        val foto = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contesto.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scala = sqrt(PIXEL_MASSIMI / (info.size.width.toDouble() * info.size.height))
            if (scala < 1) d.setTargetSize((info.size.width * scala).toInt(), (info.size.height * scala).toInt())
        }
        val trovati = LinkedHashMap<String, RectF>()
        lettore().use { lettore ->
            for (griglia in 1..3) for (riga in 0 until griglia) for (colonna in 0 until griglia) {
                val (x, largo) = tratto(foto.width, griglia, colonna)
                val (y, alto) = tratto(foto.height, griglia, riga)
                val pezzo = if (griglia == 1) foto else Bitmap.createBitmap(foto, x, y, largo, alto)
                for (c in Tasks.await(lettore.process(InputImage.fromBitmap(pezzo, 0)))) {
                    val isbn = c.rawValue?.let(Isbn::normalizza) ?: continue
                    val r = c.boundingBox ?: continue
                    trovati.putIfAbsent(isbn, RectF(r).apply { offset(x.toFloat(), y.toFloat()) })
                }
                if (pezzo !== foto) pezzo.recycle()
            }
        }
        val scala = 1600f / max(foto.width, foto.height)
        val ridotta = if (scala >= 1) foto
            else Bitmap.createScaledBitmap(foto, (foto.width * scala).toInt(), (foto.height * scala).toInt(), true)
        val k = ridotta.width.toFloat() / foto.width
        return FotoLetta(ridotta, trovati.map { (isbn, r) ->
            CodiceLetto(isbn, RectF(r.left * k, r.top * k, r.right * k, r.bottom * k))
        })
    }

    /** Inizio e lunghezza del pezzo, allargato del 20% per lato per non tagliare i codici sul bordo. */
    private fun tratto(totale: Int, parti: Int, indice: Int): Pair<Int, Int> {
        val passo = totale / parti
        val margine = if (parti == 1) 0 else passo / 5
        val inizio = max(0, indice * passo - margine)
        val fine = if (indice == parti - 1) totale else minOf(totale, (indice + 1) * passo + margine)
        return inizio to fine - inizio
    }
}
