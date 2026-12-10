package com.armsx2

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

/**
 * Boot entry point. It plays no video: it only forwards the launch Intent to [Main].
 *
 * The intro video (the bundled res/raw/boot_intro.mp4 and the user-chosen one from
 * [BootIntro]) was removed, so the activity no longer builds a VideoView, waits on a
 * timeout or swallows a tap. It stays as the launcher activity because the manifest's
 * MAIN/LAUNCHER and VIEW filters live here; moving those to Main would change the
 * exported component an external app starts.
 */
class BootSplashActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Old preview requests (App settings used to offer one) now just close.
        if (intent?.getBooleanExtra(BootIntro.EXTRA_PREVIEW, false) == true) {
            finish()
            return
        }

        val launch = Intent(this, Main::class.java)
        intent?.let { source ->
            launch.action = source.action
            if (source.data != null || source.type != null) launch.setDataAndType(source.data, source.type)
            source.categories?.forEach(launch::addCategory)
            source.extras?.let(launch::putExtras)
            source.clipData?.let(launch::setClipData)
            launch.addFlags(
                source.flags and (
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    ),
            )
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(launch)
        finish()
        // overrideActivityTransition is API 34 (Android 14); on 13 and below it
        // throws NoSuchMethodError. Fall back to the deprecated overridePendingTransition there.
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
