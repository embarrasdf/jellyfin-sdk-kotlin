package org.jellyfin.sdk.discovery

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe

class AddressCandidateHelperTests : FunSpec({
	fun getAddressCandidates(input: String) = AddressCandidateHelper(input).run {
		addCommonCandidates()
		getCandidates()
	}

	test("getAddressCandidates prefers https") {
		getAddressCandidates("demo.jellyfin.org:433/stable/").first().startsWith("https://") shouldBe true
		getAddressCandidates("http://demo.jellyfin.org:433/stable/").first()
			.startsWith("https://") shouldBe true
	}

	test("getAddressCandidates adds Jellyfin ports") {
		getAddressCandidates("localhost") shouldContain "http://localhost:8096"
		getAddressCandidates("localhost") shouldContain "https://localhost:8920"
	}

	test("getAddressCandidates accepts hostnames") {
		getAddressCandidates("localhost") shouldContain "http://localhost"
		getAddressCandidates("jellyfin.local") shouldContain "http://jellyfin.local"
		getAddressCandidates("demo.jellyfin.org") shouldContain "http://demo.jellyfin.org"
		getAddressCandidates("jellyfin.local:8096") shouldContain "http://jellyfin.local:8096"
	}

	test("getAddressCandidates accepts ipv4 addresses") {
		getAddressCandidates("127.0.0.1") shouldContain "http://127.0.0.1"
		getAddressCandidates("192.168.0.1") shouldContain "http://192.168.0.1"
		getAddressCandidates("127.0.0.1:8096") shouldContain "http://127.0.0.1:8096"
	}

	test("getAddressCandidates accepts ipv6 addresses") {
		getAddressCandidates("[::1]") shouldContain "http://[::1]"
		getAddressCandidates("[0:0:0:0:0:0:0:1]") shouldNotContain "http://[0:0:0:0:0:0:0:1]"
		getAddressCandidates("[0:0:0:0:0:0:0:1]") shouldContain "http://[::1]"
		getAddressCandidates("[::1]:8096") shouldContain "http://[::1]:8096"
		getAddressCandidates("[0:0:0:0:0:0:0:1]:8096") shouldContain "http://[::1]:8096"
	}

	test("getAddressCandidates returns empty on bad input") {
		// Invalid host
		getAddressCandidates("::").shouldBeEmpty()

		// Empty input
		getAddressCandidates("").shouldBeEmpty()

		// Port out of range
		getAddressCandidates("localhost:65536").shouldBeEmpty()
		getAddressCandidates("localhost:999999").shouldBeEmpty()
	}

	test("getAddressCandidates is case insensitive for protocol") {
		// Lowercase
		getAddressCandidates("https://localhost") shouldContain "https://localhost"

		// Uppercase
		getAddressCandidates("HTTPS://localhost") shouldContain "https://localhost"

		// Mixed
		getAddressCandidates("Https://localhost") shouldContain "https://localhost"
	}

	test("getAddressCandidates keeps and normalizes paths") {
		// Input with a directory style path ending
		getAddressCandidates("https://demo.jellyfin.org/stable/") shouldContain "https://demo.jellyfin.org/stable/"
		getAddressCandidates("https://demo.jellyfin.org/stable/") shouldNotContain "https://demo.jellyfin.org/stable"

		// Input with a non-directory style path ending
		getAddressCandidates("https://demo.jellyfin.org/stable") shouldContain "https://demo.jellyfin.org/stable/"
		getAddressCandidates("https://demo.jellyfin.org/stable") shouldNotContain "https://demo.jellyfin.org/stable"
		// Nested
		getAddressCandidates("https://demo.jellyfin.org/example/stable") shouldContain "https://demo.jellyfin.org/example/stable/"
		getAddressCandidates("https://demo.jellyfin.org/example/stable") shouldNotContain "https://demo.jellyfin.org/example/stable"

		// Input with extraneous trailing slashes
		getAddressCandidates("https://demo.jellyfin.org/unstable//") shouldContain "https://demo.jellyfin.org/unstable/"
		getAddressCandidates("https://demo.jellyfin.org/unstable//") shouldNotContain "https://demo.jellyfin.orgun/stable"
		getAddressCandidates("https://demo.jellyfin.org/unstable//") shouldNotContain "https://demo.jellyfin.org/unstable//"
		getAddressCandidates("https://demo.jellyfin.org//") shouldContain "https://demo.jellyfin.org"
		getAddressCandidates("https://demo.jellyfin.org//") shouldNotContain "https://demo.jellyfin.org/"
	}

	test("getAddressCandidates treats protocol default ports as unspecified") {
		getAddressCandidates("localhost:80") shouldBe getAddressCandidates("localhost")
		getAddressCandidates("https://localhost:443") shouldBe getAddressCandidates("https://localhost")
	}

	test("getAddressCandidates returns the same order on all platforms") {
		getAddressCandidates("Demo.Jellyfin.org/stable") shouldBe listOf(
			"https://demo.jellyfin.org/stable/",
			"https://demo.jellyfin.org:8096/stable/",
			"https://demo.jellyfin.org:8920/stable/",
			"http://demo.jellyfin.org/stable/",
			"http://demo.jellyfin.org:8096/stable/",
		)
	}

	test("getAddressCandidates rejects malformed ipv6 addresses") {
		getAddressCandidates("[1:2:3]").shouldBeEmpty()
		getAddressCandidates("[1::2::3]").shouldBeEmpty()
		getAddressCandidates("[1:2:3:4:5:6:7:8:9]").shouldBeEmpty()
		getAddressCandidates("[::1").shouldBeEmpty()
		getAddressCandidates("[2001:DB8:0:0:1:0:0:1]") shouldContain "http://[2001:db8::1:0:0:1]"
	}
})
