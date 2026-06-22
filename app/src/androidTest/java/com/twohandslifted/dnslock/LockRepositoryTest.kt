package com.twohandslifted.dnslock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LockRepositoryTest {

    private lateinit var repo: LockRepository

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("dnslock_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        repo = LockRepository(ctx)
    }

    @Test
    fun isLockedFalseByDefault() {
        assertFalse(repo.isLocked())
    }

    @Test
    fun setLockedPersists() {
        repo.setLocked(true)
        assertTrue(repo.isLocked())
        repo.setLocked(false)
        assertFalse(repo.isLocked())
    }

    @Test
    fun isPinSetFalseByDefault() {
        assertFalse(repo.isPinSet())
    }

    @Test
    fun setPinMakesPinSet() {
        repo.setPin("1234")
        assertTrue(repo.isPinSet())
    }

    @Test
    fun verifyPinTrueForCorrectPin() {
        repo.setPin("1234")
        assertTrue(repo.verifyPin("1234"))
    }

    @Test
    fun verifyPinFalseForWrongPin() {
        repo.setPin("1234")
        assertFalse(repo.verifyPin("9999"))
    }

    @Test
    fun verifyPinFalseWhenNoPinSet() {
        assertFalse(repo.verifyPin("1234"))
    }
}
