package arca.app

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import arca.core.Isbn
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

internal fun lettore(): BarcodeScanner = BarcodeScanning.getClient(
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
