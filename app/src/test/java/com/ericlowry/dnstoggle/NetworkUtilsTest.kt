package com.ericlowry.dnstoggle

import com.ericlowry.dnstoggle.util.NetworkUtils
import com.ericlowry.dnstoggle.util.NetworkUtils.HostnameValidationResult
import com.ericlowry.dnstoggle.util.stripSsidQuotes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkUtilsTest {

	@Test
	fun stripSsidQuotes_removesQuotes() {
		assertEquals("MyHomeNetwork", "\"MyHomeNetwork\"".stripSsidQuotes())
		assertEquals("MyHomeNetwork", "MyHomeNetwork\"".stripSsidQuotes())
		assertEquals("MyHomeNetwork", "\"MyHomeNetwork".stripSsidQuotes())
		assertEquals("MyHomeNetwork", "MyHomeNetwork".stripSsidQuotes())
		assertEquals("", "\"\"".stripSsidQuotes())
		assertEquals("", "".stripSsidQuotes())
	}

	@Test
	fun isValidDnsHostname_validatesCorrectly() {
		assertTrue(NetworkUtils.isValidDnsHostname("dns.google"))
		assertTrue(NetworkUtils.isValidDnsHostname("dns.nextdns.io"))
		assertTrue(NetworkUtils.isValidDnsHostname("1.1.1.1.cloudflare-dns.com"))
		assertTrue(NetworkUtils.isValidDnsHostname("1dot1dot1dot1.cloudflare-dns.com"))
		assertTrue(NetworkUtils.isValidDnsHostname("localhost"))
		assertTrue(NetworkUtils.isValidDnsHostname("a.b.c.d.e.f.g"))
		assertTrue(NetworkUtils.isValidDnsHostname("dns.xn--p1ai")) // Punycode TLD

		// Rejects pure IPv4 and IPv6 addresses
		assertFalse(NetworkUtils.isValidDnsHostname("192.168.1.50"))
		assertFalse(NetworkUtils.isValidDnsHostname("192.178.168.24"))
		assertFalse(NetworkUtils.isValidDnsHostname("1.1.1.1"))
		assertFalse(NetworkUtils.isValidDnsHostname("2606:4700:4700::1111"))
		assertFalse(NetworkUtils.isValidDnsHostname("12345"))

		// Rejects URLs, schemes, paths, and ports
		assertFalse(NetworkUtils.isValidDnsHostname("https://192.178.168.24:53"))
		assertFalse(NetworkUtils.isValidDnsHostname("https://dns.google/dns-query"))
		assertFalse(NetworkUtils.isValidDnsHostname("cloudflare-dns.com/dns-query"))
		assertFalse(NetworkUtils.isValidDnsHostname("dns.google:853"))
		assertFalse(NetworkUtils.isValidDnsHostname("tls://dns.google"))
		assertFalse(NetworkUtils.isValidDnsHostname("dns.google/"))

		// Rejects malformed hostnames
		assertFalse(NetworkUtils.isValidDnsHostname(""))
		assertFalse(NetworkUtils.isValidDnsHostname("invalid_dns"))
		assertFalse(NetworkUtils.isValidDnsHostname("-dns.google"))
		assertFalse(NetworkUtils.isValidDnsHostname("dns.google-"))
		assertFalse(NetworkUtils.isValidDnsHostname("dns.-google.com"))
		assertFalse(NetworkUtils.isValidDnsHostname("dns..google"))
		assertFalse(NetworkUtils.isValidDnsHostname("a".repeat(254)))
	}

	@Test
	fun validateDnsHostname_categorizesErrorsAndNormalizesTlsPrefix() {
		assertEquals(
			HostnameValidationResult.EMPTY,
			NetworkUtils.validateDnsHostname("   ")
		)

		// Pure IPs (even with scheme, port, or path) report IP_ADDRESS
		assertEquals(
			HostnameValidationResult.IP_ADDRESS,
			NetworkUtils.validateDnsHostname("192.168.1.50")
		)
		assertEquals(
			HostnameValidationResult.IP_ADDRESS,
			NetworkUtils.validateDnsHostname("192.178.168.24:53")
		)
		assertEquals(
			HostnameValidationResult.IP_ADDRESS,
			NetworkUtils.validateDnsHostname("https://192.178.168.24:53")
		)
		assertEquals(
			HostnameValidationResult.IP_ADDRESS,
			NetworkUtils.validateDnsHostname("https://1.1.1.1/dns-query")
		)
		assertEquals(
			HostnameValidationResult.IP_ADDRESS,
			NetworkUtils.validateDnsHostname("2606:4700:4700::1111")
		)
		assertEquals(
			HostnameValidationResult.IP_ADDRESS,
			NetworkUtils.validateDnsHostname("[2606:4700:4700::1111]:853")
		)

		// Schemes on domains report URL_SCHEME
		assertEquals(
			HostnameValidationResult.URL_SCHEME,
			NetworkUtils.validateDnsHostname("https://dns.nextdns.io/abc123")
		)
		assertEquals(
			HostnameValidationResult.URL_SCHEME,
			NetworkUtils.validateDnsHostname("https://dns.google")
		)
		assertEquals(
			HostnameValidationResult.URL_SCHEME,
			NetworkUtils.validateDnsHostname("sdns://AgcAAAAAAAAA")
		)

		// Paths on domains report URL_PATH
		assertEquals(
			HostnameValidationResult.URL_PATH,
			NetworkUtils.validateDnsHostname("cloudflare-dns.com/dns-query")
		)
		assertEquals(
			HostnameValidationResult.URL_PATH,
			NetworkUtils.validateDnsHostname("freedns.controld.com/p0")
		)
		assertEquals(
			HostnameValidationResult.URL_PATH,
			NetworkUtils.validateDnsHostname("dns.nextdns.io/abc123")
		)

		// Ports on domains report PORT_NOT_ALLOWED
		assertEquals(
			HostnameValidationResult.PORT_NOT_ALLOWED,
			NetworkUtils.validateDnsHostname("dns.nextdns.io:853")
		)
		assertEquals(
			HostnameValidationResult.PORT_NOT_ALLOWED,
			NetworkUtils.validateDnsHostname("tls://dns.nextdns.io:853")
		)

		// tls:// prefix and trailing slashes are normalized cleanly for UI convenience
		assertEquals(
			HostnameValidationResult.VALID,
			NetworkUtils.validateDnsHostname("dns.google/")
		)
		assertEquals(
			"dns.google",
			NetworkUtils.normalizeDnsHostnameInput("  dns.google/  ")
		)
		assertEquals(
			HostnameValidationResult.VALID,
			NetworkUtils.validateDnsHostname("tls://dns.nextdns.io/")
		)
		assertEquals(
			"dns.nextdns.io",
			NetworkUtils.normalizeDnsHostnameInput("  tls://dns.nextdns.io/  ")
		)

		// Malformed hostnames report INVALID_FORMAT
		assertEquals(
			HostnameValidationResult.INVALID_FORMAT,
			NetworkUtils.validateDnsHostname("bad_host_name")
		)
	}
}
