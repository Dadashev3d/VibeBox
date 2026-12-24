package com.metrolist.desktop.ui.screens

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoginDialogStartTest {
    @Test
    fun signInStartsAtGoogleEvenWithARefusedSignInStored() {
        assertTrue(opensGoogleSignIn(isSwitchingChannel = false, hasStoredSignIn = true, isSessionLive = false))
        assertTrue(opensGoogleSignIn(isSwitchingChannel = false, hasStoredSignIn = true, isSessionLive = true))
        assertTrue(opensGoogleSignIn(isSwitchingChannel = false, hasStoredSignIn = false, isSessionLive = false))
    }

    @Test
    fun channelListOpensOnlyWithAWorkingSignIn() {
        assertFalse(opensGoogleSignIn(isSwitchingChannel = true, hasStoredSignIn = true, isSessionLive = true))
        assertTrue(opensGoogleSignIn(isSwitchingChannel = true, hasStoredSignIn = true, isSessionLive = false))
        assertTrue(opensGoogleSignIn(isSwitchingChannel = true, hasStoredSignIn = false, isSessionLive = false))
    }
}
