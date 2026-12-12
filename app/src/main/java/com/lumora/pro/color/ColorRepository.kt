package com.lumora.pro.color

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException

/** Saved color settings and imported .cube files. File functions block. */
class ColorRepository(private val context: Context) {
    private val store = context.getSharedPreferences("lumora_color", Context.MODE_PRIVATE)
    private val folder = File(context.filesDir, "luts")

    fun load() = ColorSettings(
        enabled = store.getBoolean("enabled", false),
        bake = store.getBoolean("bake", false),
        preset = Preset.entries.firstOrNull { it.name == store.getString("preset", null) } ?: Preset.NATURAL,
        importedLut = store.getString("lut", null)?.takeIf { File(folder, it).isFile },
        adjustments = Adjustments(
            exposure = store.getFloat("exposure", 0f),
            contrast = store.getFloat("contrast", 0f),
            saturation = store.getFloat("saturation", 0f),
            temperature = store.getFloat("temperature", 0f),
            tint = store.getFloat("tint", 0f),
            highlights = store.getFloat("highlights", 0f),
            shadows = store.getFloat("shadows", 0f),
        ),
    )

    fun save(value: ColorSettings) {
        val a = value.adjustments
        store.edit()
            .putBoolean("enabled", value.enabled)
            .putBoolean("bake", value.bake)
            .putString("preset", value.preset.name)
            .putString("lut", value.importedLut)
            .putFloat("exposure", a.exposure)
            .putFloat("contrast", a.contrast)
            .putFloat("saturation", a.saturation)
            .putFloat("temperature", a.temperature)
            .putFloat("tint", a.tint)
            .putFloat("highlights", a.highlights)
            .putFloat("shadows", a.shadows)
            .apply()
    }

    fun importedNames(): List<String> = folder.list()?.sorted().orEmpty()

    /** Validates the picked file, then keeps a private copy. @return its name. */
    fun import(uri: Uri): String {
        val name = displayName(uri)
        require(name.endsWith(".cube", ignoreCase = true)) { "Pilih file berekstensi .cube" }
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("File tidak bisa dibuka")
        val bytes = input.use { it.readNBytesCompat(MAX_BYTES + 1) }
        require(bytes.size <= MAX_BYTES) { "File terlalu besar" }
        CubeParser.parse(bytes.decodeToString().lineSequence())
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Folder LUT tidak bisa dibuat")
        File(folder, name).writeBytes(bytes)
        return name
    }

    fun delete(name: String) {
        File(folder, name).delete()
    }

    fun read(name: String): Lut3D = File(folder, name).useLines { CubeParser.parse(it) }

    /** The LUT for [settings]; blocking and CPU heavy. */
    fun build(settings: ColorSettings): Lut3D =
        ColorPipeline.build(settings, settings.importedLut?.let(::read))

    private fun displayName(uri: Uri): String {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        // Only the last segment, so a provider cannot steer the file elsewhere.
        return File(name ?: "lut.cube").name
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (output.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private companion object {
        const val MAX_BYTES = 12 * 1024 * 1024
    }
}
