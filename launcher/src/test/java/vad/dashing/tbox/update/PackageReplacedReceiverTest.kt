package vad.dashing.tbox.update

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageReplacedReceiverTest {
    @Test
    fun postUpdateLaunchDoesNotClearHomeTask() {
        val flags = packageReplacedLaunchFlags()
        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
        assertEquals(0, flags and Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
