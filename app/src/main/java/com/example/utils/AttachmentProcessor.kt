package com.example.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Xml
import com.example.domain.models.AttachmentItem
import com.example.domain.models.AttachmentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

object AttachmentProcessor {

    private const val MAX_FILE_BYTES = 15L * 1024L * 1024L
    private const val MAX_EXTRACTED_CHARS = 24_000

    suspend fun processUri(
        context: Context,
        uri: Uri,
        supportsImageInput: Boolean
    ): Result<AttachmentItem> = withContext(Dispatchers.IO) {
        try {
            val cr = context.contentResolver
            var displayName = "attachment"
            var sizeBytes = 0L

            cr.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                }
            }

            if (sizeBytes > MAX_FILE_BYTES) {
                return@withContext Result.failure(
                    IllegalArgumentException("File '$displayName' exceeds the 15 MB limit.")
                )
            }

            val mimeType = cr.getType(uri) ?: guessMimeFromName(displayName)
            val lowerName = displayName.lowercase()

            when {
                mimeType.startsWith("image/") -> {
                    val base64 = cr.openInputStream(uri)?.use { encodeScaledImageBase64(it) }
                        ?: return@withContext Result.failure(IllegalStateException("Unable to read image."))
                    Result.success(
                        AttachmentItem(
                            id = UUID.randomUUID().toString(),
                            uriString = uri.toString(),
                            displayName = displayName,
                            mimeType = "image/jpeg",
                            sizeBytes = sizeBytes,
                            type = AttachmentType.IMAGE,
                            base64Data = base64,
                            isSupportedByCurrentModel = supportsImageInput,
                            supportNote = if (supportsImageInput) "" else "Current model does not support image input."
                        )
                    )
                }

                mimeType == "application/pdf" || lowerName.endsWith(".pdf") -> {
                    val extracted = cr.openInputStream(uri)?.use { extractPdfTextBestEffort(it) }.orEmpty()
                    val note = if (extracted.isBlank()) {
                        "Scanned or encrypted PDF: no embedded text found."
                    } else ""
                    Result.success(
                        AttachmentItem(
                            id = UUID.randomUUID().toString(),
                            uriString = uri.toString(),
                            displayName = displayName,
                            mimeType = "application/pdf",
                            sizeBytes = sizeBytes,
                            type = AttachmentType.PDF,
                            extractedText = extracted.ifBlank { "[PDF file '$displayName' contains no extractable text stream]" },
                            isSupportedByCurrentModel = true,
                            supportNote = note
                        )
                    )
                }

                lowerName.endsWith(".docx") ||
                    mimeType == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> {
                    val extracted = cr.openInputStream(uri)?.use { extractDocxText(it) }.orEmpty()
                    if (extracted.isBlank()) {
                        return@withContext Result.failure(IllegalStateException("Could not extract text from DOCX file."))
                    }
                    Result.success(
                        AttachmentItem(
                            id = UUID.randomUUID().toString(),
                            uriString = uri.toString(),
                            displayName = displayName,
                            mimeType = mimeType,
                            sizeBytes = sizeBytes,
                            type = AttachmentType.DOCX,
                            extractedText = extracted.take(MAX_EXTRACTED_CHARS),
                            isSupportedByCurrentModel = true
                        )
                    )
                }

                mimeType.startsWith("text/") ||
                    lowerName.endsWith(".txt") ||
                    lowerName.endsWith(".md") ||
                    lowerName.endsWith(".csv") ||
                    lowerName.endsWith(".json") ||
                    lowerName.endsWith(".xml") ||
                    lowerName.endsWith(".kt") ||
                    lowerName.endsWith(".java") ||
                    lowerName.endsWith(".py") -> {
                    val text = cr.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        val buf = CharArray(MAX_EXTRACTED_CHARS)
                        val read = reader.read(buf)
                        if (read > 0) String(buf, 0, read) else ""
                    }.orEmpty()
                    Result.success(
                        AttachmentItem(
                            id = UUID.randomUUID().toString(),
                            uriString = uri.toString(),
                            displayName = displayName,
                            mimeType = mimeType.ifBlank { "text/plain" },
                            sizeBytes = sizeBytes,
                            type = AttachmentType.TEXT,
                            extractedText = text,
                            isSupportedByCurrentModel = true
                        )
                    )
                }

                else -> Result.failure(
                    IllegalArgumentException("Unsupported file format ($displayName). Supported: Images, PDF, DOCX, TXT/code.")
                )
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Failed to process attachment: ${e.message}"))
        }
    }

    private fun encodeScaledImageBase64(input: InputStream): String? {
        val rawBytes = input.readBytes()
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOpts)
        var sampleSize = 1
        val maxDim = 1536
        while (boundsOpts.outWidth / sampleSize > maxDim || boundsOpts.outHeight / sampleSize > maxDim) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return null
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        bitmap.recycle()
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    private fun extractDocxText(input: InputStream): String {
        val sb = StringBuilder()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val parser = Xml.newPullParser()
                    parser.setInput(zip, "UTF-8")
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        if (event == XmlPullParser.START_TAG && parser.name == "p") {
                            if (sb.isNotEmpty()) sb.append("\n")
                        } else if (event == XmlPullParser.TEXT) {
                            sb.append(parser.text)
                        }
                        event = parser.next()
                    }
                    break
                }
                entry = zip.nextEntry
            }
        }
        return sb.toString().trim()
    }

    /**
     * Lightweight pure-Kotlin PDF text extractor that inspects PDF text operators
     * (Tj / TJ) inside uncompressed and FlateDecode content streams.
     */
    private fun extractPdfTextBestEffort(input: InputStream): String {
        val bytes = input.readBytes()
        val content = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()

        // 1. Try extracting from plain-text streams
        extractPdfTextOperators(content, out)

        // 2. Try decompressing FlateDecode streams
        var idx = 0
        while (idx < bytes.size && out.length < MAX_EXTRACTED_CHARS) {
            val streamPos = content.indexOf("stream", idx)
            if (streamPos < 0) break
            val endStreamPos = content.indexOf("endstream", streamPos + 6)
            if (endStreamPos < 0) break

            var dataStart = streamPos + 6
            if (dataStart < bytes.size && bytes[dataStart] == '\r'.code.toByte()) dataStart++
            if (dataStart < bytes.size && bytes[dataStart] == '\n'.code.toByte()) dataStart++
            val dataEnd = endStreamPos.coerceAtMost(bytes.size)
            if (dataEnd > dataStart) {
                val slice = bytes.copyOfRange(dataStart, dataEnd)
                try {
                    val inflater = Inflater()
                    inflater.setInput(slice)
                    val buffer = ByteArray(4096)
                    val decompressed = ByteArrayOutputStream()
                    while (!inflater.finished()) {
                        val count = inflater.inflate(buffer)
                        if (count == 0) break
                        decompressed.write(buffer, 0, count)
                        if (decompressed.size() > 512_000) break
                    }
                    inflater.end()
                    val decoded = decompressed.toString(Charsets.ISO_8859_1.name())
                    extractPdfTextOperators(decoded, out)
                } catch (_: Exception) {
                    // Not a zlib stream or unsupported filter
                }
            }
            idx = endStreamPos + 9
        }
        return out.toString().trim().take(MAX_EXTRACTED_CHARS)
    }

    private fun extractPdfTextOperators(source: String, out: StringBuilder) {
        val literalRegex = Regex("\\(([^()\\\\]{1,400}|\\\\.)*\\)\\s*Tj")
        for (match in literalRegex.findAll(source)) {
            val raw = match.value.substringBeforeLast(")").removePrefix("(")
            val cleaned = raw.replace("\\n", "\n").replace("\\(", "(").replace("\\)", ")")
            if (cleaned.any { it.isLetterOrDigit() }) {
                out.append(cleaned).append(" ")
            }
        }
        val arrayRegex = Regex("\\[(.*?)]\\s*TJ", RegexOption.DOT_MATCHES_ALL)
        for (match in arrayRegex.findAll(source)) {
            val inner = match.groupValues[1]
            val parts = Regex("\\(([^()\\\\]*|\\\\.)*\\)").findAll(inner)
            for (p in parts) {
                val t = p.value.removePrefix("(").removeSuffix(")")
                    .replace("\\(", "(").replace("\\)", ")")
                if (t.isNotEmpty()) out.append(t)
            }
            out.append(" ")
        }
    }

    private fun guessMimeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".docx") -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            else -> "text/plain"
        }
    }
}
