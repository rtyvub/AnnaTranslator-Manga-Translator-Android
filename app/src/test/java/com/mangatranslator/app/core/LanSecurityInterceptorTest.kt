package com.mangatranslator.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanSecurityInterceptorTest {

    @Test
    fun `allows loopback and private RFC1918 LAN hosts for self-hosted GPU backend`() {
        assertTrue(LanSecurityInterceptor.isLoopbackOrPrivateLan("localhost"))
        assertTrue(LanSecurityInterceptor.isLoopbackOrPrivateLan("127.0.0.1"))
        assertTrue(LanSecurityInterceptor.isLoopbackOrPrivateLan("10.0.2.2"))
        assertTrue(LanSecurityInterceptor.isLoopbackOrPrivateLan("192.168.1.42"))
        assertTrue(LanSecurityInterceptor.isLoopbackOrPrivateLan("172.16.0.5"))
    }

    @Test
    fun `blocks unencrypted public domains`() {
        assertFalse(LanSecurityInterceptor.isLoopbackOrPrivateLan("generativelanguage.googleapis.com"))
        assertFalse(LanSecurityInterceptor.isLoopbackOrPrivateLan("api.openai.com"))
        assertFalse(LanSecurityInterceptor.isLoopbackOrPrivateLan("example.com"))
    }
}
