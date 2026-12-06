package io.github.nandomango702.stpuzzlerelay

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.core.app.TaskStackBuilder
import io.github.nandomango702.stpuzzlerelay.launch.GameGenerator

class SGTPuzzles : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.TESTER_BUILD) {
            // Tester builds: the brief screen is the front door,
            // whatever deep link or restore brought us here. The
            // brief activity is referenced by class name (it lives
            // in the flavor's own source set, so the standard
            // variant ships no tester code and cannot link to it).
            if (GameGenerator.executableIsMissing(this)) {
                finish()
                return
            }
            startActivity(Intent().setClassName(this, BuildConfig.TESTER_BRIEF_CLASS))
            finish()
            return
        }
        if (GameGenerator.executableIsMissing(this)) {
            finish()
            return
        }
        TaskStackBuilder.create(this)
            .addNextIntentWithParentStack(intent.setClass(this, GamePlay::class.java))
            .startActivities()
        finish()
    }
}