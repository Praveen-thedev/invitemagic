package com.invitemagic.auth;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;

class ClientAddressTests {
    private final ClientAddress addresses = new ClientAddress("10.5.0.9, 2001:db8::2", "none");

    @Test void acceptsOneLiteralFromEitherExactProxyAndNormalizesMappedAddresses() {
        assertEquals("192.0.2.5", resolve("10.5.0.9", "::ffff:192.0.2.5"));
        assertEquals("2001:db8:0:0:0:0:0:14", resolve("2001:db8:0:0::2", "2001:db8::14"));
        assertEquals("192.0.2.5", resolve("::ffff:10.5.0.9", "192.0.2.5"));
    }

    @Test void directAndUntrustedPeersKeepTheirOwnAddress() {
        assertEquals("10.5.0.8", resolve("10.5.0.8", "192.0.2.5"));
        var direct = new ClientAddress("", "none");
        assertEquals("10.5.0.9", direct.forRateLimit(request("10.5.0.9", "192.0.2.5")));
        assertEquals("unknown", resolve("unparseable", "192.0.2.5"));
    }

    @Test void malformedMissingOrMultipleTrustedValuesUseOneBoundedFallbackIdentity() {
        for (var value : new String[]{"", "192.0.2.55,192.0.2.56", "192.0.2.55:7", "192.0.2",
                "[2001:db8::1]", "2001:db8::1%5", "192.000.2.1", "localhost", "0.0.0.0", "ff02::1",
                "192.0.2.999", " 192.0.2.1", "1".repeat(1024)}) {
            assertEquals("10.5.0.9", resolve("10.5.0.9", value), value);
        }
        assertEquals("10.5.0.9", resolve("10.5.0.9"));
        assertEquals("10.5.0.9", resolve("10.5.0.9", "192.0.2.1", "192.0.2.2"));
    }

    @Test void configurationRejectsHostnamesWildcardsPrefixesAndContainerHeaderRewriting() {
        for (var value : new String[]{"localhost", "10.5.0.0/24", "*", "::", "224.0.0.1",
                "10.5.0.9,", "10.5.0.9,::ffff:10.5.0.9",
                IntStream.range(1, 18).mapToObj(i -> "10.5.0." + i).collect(java.util.stream.Collectors.joining(","))}) {
            assertThrows(IllegalArgumentException.class, () -> new ClientAddress(value, "none"), value);
        }
        assertThrows(IllegalArgumentException.class, () -> new ClientAddress("", "framework"));
        assertThrows(IllegalArgumentException.class, () -> new ClientAddress("10.5.0.9", "native"));
    }

    private String resolve(String remote, String... values) {
        return addresses.forRateLimit(request(remote, values));
    }

    private static MockHttpServletRequest request(String remote, String... values) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(remote);
        request.addHeader("X-Forwarded-For", "192.0.2.99");
        request.addHeader("X-Real-IP", "192.0.2.98");
        request.addHeader("Forwarded", "for=192.0.2.97");
        for (var value : values) request.addHeader(ClientAddress.HEADER, value);
        return request;
    }
}
