package com.gymtracker.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gymtracker.config.PasswordConfig;
import com.gymtracker.config.SecurityConfig;
import com.gymtracker.controller.AuthController;
import com.gymtracker.controller.HealthController;
import com.gymtracker.exception.GlobalExceptionHandler;
import com.gymtracker.model.User;
import com.gymtracker.repository.UserRepository;
import com.gymtracker.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@WebMvcTest(controllers = {AuthController.class, HealthController.class}, properties = {
        "gym.security.proxy.mode=trusted-proxy",
        "gym.security.proxy.trusted-proxies=127.0.0.1",
        "gym.security.proxy.allowed-hosts=localhost,127.0.0.1",
        "gym.security.proxy.require-trusted-proxy=true",
        "gym.security.proxy.shared-secret=0123456789abcdef0123456789abcdef",
        "gym.security.proxy.trusted-proto=https",
        "gym.security.rate-limit.login.max-requests=2",
        "gym.security.rate-limit.login.window=60s"
})
@Import({
        SecurityConfig.class,
        PasswordConfig.class,
        GlobalExceptionHandler.class,
        LoginAuthenticationProvider.class,
        RegistrationService.class
})
class TrustedProxySecurityTest {

    private static final String PROXY_SECRET = "0123456789abcdef0123456789abcdef";
    private static final String PASSWORD = "Proxy-Test-Password!2026";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private PasswordEncoder encoder;
    @Autowired private AuthRateLimiter rateLimiter;
    @MockitoBean private UserRepository users;

    @BeforeEach
    void setUp() {
        rateLimiter.clear();
        when(users.findByUsernameIgnoreCase("gymstudent")).thenReturn(Optional.of(
                new User(42L, "gymstudent", "student@example.com", encoder.encode(PASSWORD))));
    }

    @Test
    void rejectsDirectRequestWithoutVerifiedProxyBoundary() throws Exception {
        // From untrusted peer IP -> 403
        mvc.perform(get("/api/health/live")
                        .with(req -> { req.setRemoteAddr("203.0.113.5"); return req; })
                        .header("Host", "localhost")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET))
                .andExpect(status().isForbidden());

        // From trusted IP without secret -> 403
        mvc.perform(get("/api/health/live")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .header("X-Forwarded-For", "198.51.100.1")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost"))
                .andExpect(status().isForbidden());
    }

    @Test
    void verifiedProxyPreservesSchemeHostHstsAndUsesRightmostUntrustedClientIp() throws Exception {
        // Verified proxy request sets isSecure=true -> Spring Security emits Strict-Transport-Security.
        MvcResult csrfRes = mvc.perform(get("/api/auth/csrf")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost:8443")
                        .header("X-Forwarded-For", "198.51.100.99, 203.0.113.7")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost:8443")
                        .header("X-Forwarded-Port", "8443")
                        .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET))
                .andExpect(status().isOk())
                .andExpect(header().exists("Strict-Transport-Security"))
                .andReturn();

        assertEquals(200, csrfRes.getResponse().getStatus());
        assertNotNull(csrfRes.getResponse().getHeader("Strict-Transport-Security"));

        // Verify directly what downstream filters/controllers receive from TrustedProxyFilter.
        TrustedProxyProperties props = new TrustedProxyProperties();
        props.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        props.setTrustedProxies(List.of("127.0.0.1"));
        props.setAllowedHosts(List.of("localhost", "127.0.0.1"));
        props.setRequireTrustedProxy(true);
        props.setSharedSecret(PROXY_SECRET);
        props.setTrustedProto("https");
        TrustedProxyFilter filter = new TrustedProxyFilter(props.validateAndResolve());
        org.springframework.mock.web.MockHttpServletRequest rawReq =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/auth/csrf");
        rawReq.setRemoteAddr("127.0.0.1");
        rawReq.addHeader("Host", "localhost:8443");
        rawReq.addHeader("X-Forwarded-For", "198.51.100.99, 203.0.113.7");
        rawReq.addHeader("X-Forwarded-Proto", "https");
        rawReq.addHeader("X-Forwarded-Host", "localhost:8443");
        rawReq.addHeader("X-Forwarded-Port", "8443");
        rawReq.addHeader(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET);
        org.springframework.mock.web.MockHttpServletResponse rawRes =
                new org.springframework.mock.web.MockHttpServletResponse();
        filter.doFilter(rawReq, rawRes, (wrappedReq, wrappedRes) -> {
            assertTrue(wrappedReq.isSecure());
            assertEquals("https", wrappedReq.getScheme());
            assertEquals("localhost", wrappedReq.getServerName());
            assertEquals(8443, wrappedReq.getServerPort());
            // Rightmost untrusted IP is 203.0.113.7 (spoofed leftmost 198.51.100.99 is ignored).
            assertEquals("203.0.113.7", wrappedReq.getRemoteAddr());
        });

        JsonNode csrf = mapper.readTree(csrfRes.getResponse().getContentAsString());
        MockHttpSession session = (MockHttpSession) csrfRes.getRequest().getSession(false);

        // Two attempts with different prepended spoofed leftmost IPs share the SAME real client bucket (203.0.113.7).
        for (String spoofedLeft : List.of("192.0.2.1", "192.0.2.2")) {
            mvc.perform(post("/api/auth/login")
                            .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                            .session(session)
                            .header("Host", "localhost:8443")
                            .header("X-Forwarded-For", spoofedLeft + ", 203.0.113.7")
                            .header("X-Forwarded-Proto", "https")
                            .header("X-Forwarded-Host", "localhost:8443")
                            .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET)
                            .header(csrf.path("headerName").asText(), csrf.path("token").asText())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"gymstudent\",\"password\":\"Wrong-Secret!1\"}"))
                    .andExpect(status().isUnauthorized());
        }

        // 3rd attempt with another spoofed leftmost IP is rate-limited (429).
        mvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .session(session)
                        .header("Host", "localhost:8443")
                        .header("X-Forwarded-For", "192.0.2.3, 203.0.113.7")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost:8443")
                        .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET)
                        .header(csrf.path("headerName").asText(), csrf.path("token").asText())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"gymstudent\",\"password\":\"Wrong-Secret!1\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void rejectsSpoofedHostForwardedHostOrDowngradedProto() throws Exception {
        // Untrusted Host header -> 400
        mvc.perform(get("/api/health/live")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "evil.example")
                        .header("X-Forwarded-For", "203.0.113.7")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET))
                .andExpect(status().isBadRequest());

        // Untrusted X-Forwarded-Host -> 400
        mvc.perform(get("/api/health/live")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .header("X-Forwarded-For", "203.0.113.7")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "evil.example")
                        .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET))
                .andExpect(status().isBadRequest());

        // Downgraded X-Forwarded-Proto: http -> 400
        mvc.perform(get("/api/health/live")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .header("X-Forwarded-For", "203.0.113.7")
                        .header("X-Forwarded-Proto", "http")
                        .header("X-Forwarded-Host", "localhost")
                        .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET))
                .andExpect(status().isBadRequest());

        // Non-IP garbage in X-Forwarded-For -> 400 (never triggers DNS lookup)
        mvc.perform(get("/api/health/live")
                        .with(req -> { req.setRemoteAddr("127.0.0.1"); return req; })
                        .header("Host", "localhost")
                        .header("X-Forwarded-For", "not-an-ip.invalid")
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Host", "localhost")
                        .header(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET))
                .andExpect(status().isBadRequest());
    }

    @Test
    void trustedProxyPropertiesFailClosedOnMissingOrUnsafeConfig() {
        TrustedProxyProperties missingProxies = new TrustedProxyProperties();
        missingProxies.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        missingProxies.setAllowedHosts(List.of("localhost"));
        assertThrows(IllegalStateException.class, missingProxies::validateAndResolve);

        TrustedProxyProperties wildcardProxy = new TrustedProxyProperties();
        wildcardProxy.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        wildcardProxy.setTrustedProxies(List.of("0.0.0.0"));
        wildcardProxy.setAllowedHosts(List.of("localhost"));
        assertThrows(IllegalStateException.class, wildcardProxy::validateAndResolve);

        TrustedProxyProperties missingHosts = new TrustedProxyProperties();
        missingHosts.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        missingHosts.setTrustedProxies(List.of("127.0.0.1"));
        assertThrows(IllegalStateException.class, missingHosts::validateAndResolve);

        TrustedProxyProperties wildcardHost = new TrustedProxyProperties();
        wildcardHost.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        wildcardHost.setTrustedProxies(List.of("127.0.0.1"));
        wildcardHost.setAllowedHosts(List.of("*.example.com"));
        assertThrows(IllegalStateException.class, wildcardHost::validateAndResolve);

        TrustedProxyProperties shortSecret = new TrustedProxyProperties();
        shortSecret.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        shortSecret.setTrustedProxies(List.of("127.0.0.1"));
        shortSecret.setAllowedHosts(List.of("localhost"));
        shortSecret.setSharedSecret("too-short");
        assertThrows(IllegalStateException.class, shortSecret::validateAndResolve);

        // Framework, blank, or unrecognized forward-headers-strategy (and CloudPlatform auto-detection) is refused by SecurityConfig.
        for (String variant : List.of(
                "server.forward-headers-strategy=",
                "server.forward-headers-strategy=framework",
                "server.forwardHeadersStrategy=framework",
                "server.forward-headers-strategy=native",
                "server.forward-headers-strategy=bogus")) {
            new org.springframework.boot.test.context.runner.WebApplicationContextRunner()
                    .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations.of(
                            org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration.class,
                            org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration.class))
                    .withUserConfiguration(SecurityConfig.class)
                    .withBean(LoginAuthenticationProvider.class, () -> org.mockito.Mockito.mock(LoginAuthenticationProvider.class))
                    .withPropertyValues(variant)
                    .run(ctx -> assertThat(ctx.getStartupFailure())
                            .hasRootCauseMessage(
                                    "server.forward-headers-strategy must remain 'none'; use gym.security.proxy.* for verified proxy trust."));
        }

        // Unset forward-headers-strategy when Kubernetes CloudPlatform is active would trigger RemoteIpValve -> refused.
        new org.springframework.boot.test.context.runner.WebApplicationContextRunner()
                .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations.of(
                        org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration.class,
                        org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration.class))
                .withUserConfiguration(SecurityConfig.class)
                .withBean(LoginAuthenticationProvider.class, () -> org.mockito.Mockito.mock(LoginAuthenticationProvider.class))
                .withInitializer(ctx -> ctx.getEnvironment().getPropertySources().addFirst(
                        new org.springframework.core.env.SystemEnvironmentPropertySource(
                                "systemEnvironment", java.util.Map.of(
                                        "KUBERNETES_SERVICE_HOST", "10.96.0.1",
                                        "KUBERNETES_SERVICE_PORT", "443"))))
                .run(ctx -> assertThat(ctx.getStartupFailure())
                        .hasRootCauseMessage(
                                "server.forward-headers-strategy must remain 'none'; use gym.security.proxy.* for verified proxy trust."));

        // Direct server.tomcat.remoteip.* properties are also refused by SecurityConfig.
        for (String variant : List.of(
                "server.tomcat.remoteip.remote-ip-header=X-Forwarded-For",
                "server.tomcat.remoteip.protocolHeader=X-Forwarded-Proto")) {
            new org.springframework.boot.test.context.runner.WebApplicationContextRunner()
                    .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations.of(
                            org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration.class,
                            org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration.class))
                    .withUserConfiguration(SecurityConfig.class)
                    .withBean(LoginAuthenticationProvider.class, () -> org.mockito.Mockito.mock(LoginAuthenticationProvider.class))
                    .withPropertyValues(variant)
                    .run(ctx -> assertThat(ctx.getStartupFailure())
                            .hasRootCauseMessage(
                                    "server.tomcat.remoteip.* must not be configured; use gym.security.proxy.* for verified proxy trust."));
        }
    }

    @Test
    void cidrAllowlistMatchesInsideNarrowRangeRejectsOutsideAndPreventsBroadHopSkipping() throws Exception {
        TrustedProxyProperties cidrProps = new TrustedProxyProperties();
        cidrProps.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        cidrProps.setTrustedProxies(List.of("10.20.0.0/24", "fd12:3456:789a:1::/64", "::ffff:127.0.0.1"));
        cidrProps.setAllowedHosts(List.of("tracker.internal.test"));
        cidrProps.setRequireTrustedProxy(true);
        cidrProps.setSharedSecret(PROXY_SECRET);
        cidrProps.setTrustedProto("https");

        TrustedProxyProperties.ValidatedConfig validated = cidrProps.validateAndResolve();
        assertTrue(validated.isTrustedProxy("10.20.0.42"));
        assertTrue(validated.isTrustedProxy("fd12:3456:789a:1::42"));
        assertTrue(validated.isTrustedProxy("::ffff:127.0.0.1"));
        assertTrue(validated.isTrustedProxy("127.0.0.1"));
        assertFalse(validated.isTrustedProxy("10.20.1.42"));
        assertFalse(validated.isTrustedProxy("fd12:3456:789a:2::42"));
        assertFalse(validated.isTrustedProxy("fe80::1"));

        TrustedProxyFilter filter = new TrustedProxyFilter(validated);
        org.springframework.mock.web.MockHttpServletRequest inRangeReq =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/health/live");
        inRangeReq.setRemoteAddr("10.20.0.55");
        inRangeReq.addHeader("Host", "tracker.internal.test");
        inRangeReq.addHeader("X-Forwarded-Proto", "https");
        inRangeReq.addHeader("X-Forwarded-Host", "tracker.internal.test");
        // 10.20.1.50 is a private client outside the narrow 10.20.0.0/24 proxy subnet, so it must NOT be skipped.
        inRangeReq.addHeader("X-Forwarded-For", "192.0.2.88, 10.20.1.50, 10.20.0.99");
        inRangeReq.addHeader(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET);
        org.springframework.mock.web.MockHttpServletResponse inRangeRes =
                new org.springframework.mock.web.MockHttpServletResponse();
        filter.doFilter(inRangeReq, inRangeRes, (wrappedReq, wrappedRes) ->
                assertEquals("10.20.1.50", wrappedReq.getRemoteAddr()));
        assertEquals(200, inRangeRes.getStatus());

        org.springframework.mock.web.MockHttpServletRequest outsideRangeReq =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/health/live");
        outsideRangeReq.setRemoteAddr("10.20.1.55");
        outsideRangeReq.addHeader("Host", "tracker.internal.test");
        outsideRangeReq.addHeader("X-Forwarded-Proto", "https");
        outsideRangeReq.addHeader("X-Forwarded-Host", "tracker.internal.test");
        outsideRangeReq.addHeader("X-Forwarded-For", "203.0.113.15");
        outsideRangeReq.addHeader(TrustedProxyFilter.PROXY_SECRET_HEADER, PROXY_SECRET);
        org.springframework.mock.web.MockHttpServletResponse outsideRangeRes =
                new org.springframework.mock.web.MockHttpServletResponse();
        filter.doFilter(outsideRangeReq, outsideRangeRes, (wrappedReq, wrappedRes) ->
                fail("Untrusted peer outside CIDR must not invoke filter chain"));
        assertEquals(403, outsideRangeRes.getStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "127.0.0.1", "127.0.0.0/24", "10.20.0.0/24", "172.16.10.0/24", "192.168.1.0/24",
            "::1", "::1/128", "fd12:3456:789a:1::/64", "fc00::/64", "::ffff:7f00:1"
    })
    void acceptsExplicitLoopbackAndNarrowPrivateProxyNetworks(String validEntry) {
        TrustedProxyProperties props = new TrustedProxyProperties();
        props.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        props.setTrustedProxies(List.of(validEntry));
        props.setAllowedHosts(List.of("tracker.internal.test"));
        assertDoesNotThrow(props::validateAndResolve);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // Public Internet IPs & CIDRs
            "8.8.8.8", "203.0.113.5", "203.0.113.0/24", "128.0.0.0/1", "64.0.0.0/2",
            "2000::/3", "2001:db8::/64", "fe80::1",
            // Broad loopback/private subnets
            "127.0.0.0/8", "10.0.0.0/8", "10.0.0.0/16", "10.20.0.0/23",
            "172.16.0.0/12", "192.168.0.0/16", "fd00::/8", "fd12:3456:789a::/48", "fd12:3456:789a::/63",
            "::1/64",
            // Malformed / wildcard / zone-id / host-bit CIDRs
            "0.0.0.0/0", "::/0", "0.0.0.0/8", "10.20.0.5/24",
            "10.20.0.0/33", "10.20.0.0/-1", "10.20.0.0/abc", "fd12:3456:789a:1::/129",
            "proxy.internal/24", "10.20.0.0/24/8", "10.20.0.0 /24", "fe80::1%eth0", "::1%lo"
    })
    void rejectsPublicBroadAndMalformedProxyNetworks(String rejectedEntry) {
        TrustedProxyProperties props = new TrustedProxyProperties();
        props.setMode(TrustedProxyProperties.Mode.TRUSTED_PROXY);
        props.setTrustedProxies(List.of(rejectedEntry));
        props.setAllowedHosts(List.of("tracker.internal.test"));
        IllegalStateException error = assertThrows(IllegalStateException.class, props::validateAndResolve);
        assertEquals("Invalid, public, or overly broad IP/CIDR in gym.security.proxy.trusted-proxies.",
                error.getMessage());
    }

    @Test
    void ipv6NormalizationZoneRejectionAndProxyNetworkImmutability() {
        assertEquals("::1", TrustedProxyProperties.parseIpLiteral("0:0:0:0:0:0:0:1"));
        assertEquals("::1", TrustedProxyProperties.parseIpLiteral("[::1]"));
        assertEquals("127.0.0.1", TrustedProxyProperties.parseIpLiteral("::ffff:127.0.0.1"));
        assertEquals("127.0.0.1", TrustedProxyProperties.parseIpLiteral("0000:0000:0000:0000:0000:ffff:127.0.0.1"));
        assertEquals("127.0.0.1", TrustedProxyProperties.parseIpLiteral("::ffff:7f00:1"));
        assertEquals("10.20.0.5", TrustedProxyProperties.parseIpLiteral("0:0:0:0:0:ffff:0a14:0005"));
        assertEquals("10.20.0.5", TrustedProxyProperties.parseIpLiteral("[::ffff:0a14:0005]"));
        assertEquals("fd12:3456:789a:1:0:0:0:42", TrustedProxyProperties.parseIpLiteral("fd12:3456:789a:1::42"));

        // Reject zone identifiers and deprecated non-mapped IPv4-compatible IPv6 syntax
        assertNull(TrustedProxyProperties.parseIpLiteral("fe80::1%eth0"));
        assertNull(TrustedProxyProperties.parseIpLiteral("::1%lo"));
        assertNull(TrustedProxyProperties.parseIpLiteral("::127.0.0.1"));
        assertNull(TrustedProxyProperties.parseIpLiteral("[]"));

        TrustedProxyProperties.ProxyNetwork first = TrustedProxyProperties.ProxyNetwork.parse("10.20.0.0/24");
        TrustedProxyProperties.ProxyNetwork second = TrustedProxyProperties.ProxyNetwork.parse("10.20.0.0/24");
        assertNotNull(first);
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());

        // Defensive clone check: mutating returned byte[] cannot corrupt ProxyNetwork state.
        byte[] leakedCopy = first.networkAddress();
        leakedCopy[0] = 0;
        assertTrue(first.matches("10.20.0.55"));
        assertFalse(first.matches("0.20.0.55"));
        assertEquals((byte) 10, first.networkAddress()[0]);
    }
}
