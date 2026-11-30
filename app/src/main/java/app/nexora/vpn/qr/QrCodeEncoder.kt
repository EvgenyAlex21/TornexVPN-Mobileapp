package app.tornex.vpn.qr

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.nio.charset.StandardCharsets
import java.util.EnumMap

/** Creates a QR bitmap for a single profile payload. Payloads are intentionally bounded. */
object QrCodeEncoder {
    const val MAX_PAYLOAD_BYTES = 1_800

    fun encode(payload: String, size: Int = 960): Bitmap {
        require(size in 256..1_600) { "Недопустимый размер QR-кода" }
        val value = payload.trim()
        require(value.isNotEmpty()) { "Пустая конфигурация" }
        val byteCount = value.toByteArray(StandardCharsets.UTF_8).size
        require(byteCount <= MAX_PAYLOAD_BYTES) {
            "Конфигурация слишком большая для QR ($byteCount байт). Используйте экспорт JSON."
        }

        val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
            put(EncodeHintType.CHARACTER_SET, "UTF-8")
            put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M)
            put(EncodeHintType.MARGIN, 2)
        }
        val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size, hints)
        val pixels = IntArray(size * size) { index ->
            if (matrix.get(index % size, index / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
