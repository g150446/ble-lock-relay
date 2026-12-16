package io.github.blelockrelay.controller

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostPolicyTest {
    @Test fun onlyTailscaleRange() {
        assertTrue(HostPolicy.isTailscaleAddress("100.64.0.1"))
        assertTrue(HostPolicy.isTailscaleAddress("100.127.255.254"))
        assertFalse(HostPolicy.isTailscaleAddress("100.63.255.255"))
        assertFalse(HostPolicy.isTailscaleAddress("100.128.0.1"))
        assertFalse(HostPolicy.isTailscaleAddress("192.168.1.10"))
        assertFalse(HostPolicy.isTailscaleAddress("example.com"))
        assertFalse(HostPolicy.isTailscaleAddress("100.64.0.01"))
    }
}
