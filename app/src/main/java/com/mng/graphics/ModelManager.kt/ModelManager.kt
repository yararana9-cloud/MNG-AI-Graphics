package com.mng.graphics

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object ModelManager {
    private const val FILE_NAME = "real_esrgan_x4v3.tflite"
    private const val MODEL_URL = "https://github.com/john-rocky/LiteRT-Models/releases/download/v1/real_esrgan_x4v3.tflite"
    private const val MIN_BYTES = 2_000_000L
    private const val MAX_BYTES = 20_000_000L

    fun modelFile(context: Context) = File(File(context.filesDir, "models"), FILE_NAME)
    fun isReady(context: Context): Boolean {
        val f = modelFile(context)
        return f.isFile && f.length() in MIN_BYTES..MAX_BYTES
    }
    fun ensureModel(context: Context, progress: (Int) -> Unit): File {
        val destination = modelFile(context)
        if (isReady(context)) return destination
        destination.parentFile?.mkdirs()
        val temp = File(destination.parentFile, "$FILE_NAME.part")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MNG-AI-Graphics-Android")
            }
            check(connection.responseCode in 200..299) { "تعذر تنزيل نموذج الذكاء الاصطناعي: HTTP ${connection.responseCode}" }
            val expected = connection.contentLengthLong
            var total = 0L
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val count = input.read(buffer)
                        if (count &lt; 0) break
                        total += count
                        check(total &lt;= MAX_BYTES) { "حجم النموذج أكبر من المتوقع" }
                        output.write(buffer, 0, count)
                        if (expected &gt; 0) progress((total * 100 / expected).toInt().coerceIn(0, 99))
                    }
                    output.flush()
                }
            }
            check(total in MIN_BYTES..MAX_BYTES) { "ملف النموذج ناقص أو غير صالح" }
            if (!temp.renameTo(destination)) {
                destination.delete()
                check(temp.renameTo(destination)) { "تعذر حفظ النموذج" }
            }
            progress(100)
            return destination
        } catch (e: Exception) {
            temp.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }
}
