package com.peek

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Launched by holding the side button (Peek is the digital assistant app). No screen of its own:
 *  it flips translating on/off and disappears. If setup isn't finished, it opens Peek instead. */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!TranslateService.setOn(!TranslateService.enabled))
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
