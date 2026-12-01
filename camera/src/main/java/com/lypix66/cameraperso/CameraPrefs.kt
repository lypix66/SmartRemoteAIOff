package com.lypix66.cameraperso

import android.content.Context
import android.util.Size
import androidx.camera.core.ImageCapture

enum class QualityLevel(val label: String, val size: Size?) {
    LOW("2 MP", Size(1600, 1200)),
    STANDARD("12 MP", Size(4000, 3000)),
    MAX("Max", null),
}

enum class VideoQuality(val label: String) { UHD("4K"), FHD("Full HD"), HD("HD") }

enum class Ratio(val label: String) { R4_3("4:3"), R16_9("16:9") }

/** Shooting modes. NIGHT/PORTRAIT/HDR use the phone maker's CameraX extensions when available. */
enum class Mode(val label: String) { NIGHT("Nuit"), PORTRAIT("Portrait"), PHOTO("Photo"), HDR("HDR"), VIDEO("Vidéo") }

/** Remembered settings, plus the lenses that failed on this phone so they are never opened by default. */
class CameraPrefs(context: Context) {
    private val p = context.getSharedPreferences("camera", Context.MODE_PRIVATE)

    var lensId: String?
        get() = p.getString("lens", null)
        set(v) = p.edit().putString("lens", v).apply()
    var quality: QualityLevel
        get() = runCatching { QualityLevel.valueOf(p.getString("quality", "")!!) }.getOrDefault(QualityLevel.STANDARD)
        set(v) = p.edit().putString("quality", v.name).apply()
    var videoQuality: VideoQuality
        get() = runCatching { VideoQuality.valueOf(p.getString("vquality", "")!!) }.getOrDefault(VideoQuality.FHD)
        set(v) = p.edit().putString("vquality", v.name).apply()
    var ratio: Ratio
        get() = runCatching { Ratio.valueOf(p.getString("ratio", "")!!) }.getOrDefault(Ratio.R4_3)
        set(v) = p.edit().putString("ratio", v.name).apply()
    var grid: Boolean
        get() = p.getBoolean("grid", true)
        set(v) = p.edit().putBoolean("grid", v).apply()
    var timer: Int
        get() = p.getInt("timer", 0)
        set(v) = p.edit().putInt("timer", v).apply()
    var flash: Int
        get() = p.getInt("flash", ImageCapture.FLASH_MODE_OFF)
        set(v) = p.edit().putInt("flash", v).apply()
    var brokenLenses: Set<String>
        get() = p.getStringSet("broken", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("broken", v).apply()
}
