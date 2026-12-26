package com.foodview.account.security;

import com.foodview.account.enums.AccountRole;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class JwtServiceTest {

    private static final String TEST_SECRET = "unit-test-jwt-secret-key-at-least-32-bytes-long";

    @Test
    void issuesSevenDayMinimalPayloadTokenWithoutScopeClaims() {
        SecretKey key = new SecretKeySpec(TEST_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        JwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        JwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();

        Instant fixedNow = Instant.parse("2026-12-25T04:00:00Z"); // 12:00:00 Asia/Shanghai
        JwtService jwtService = new JwtService(encoder, 7L, Clock.fixed(fixedNow, JwtService.APP_ZONE));

        JwtService.IssuedToken issued = jwtService.issueToken(42L, AccountRole.STALL_STAFF);
        Jwt decoded = decoder.decode(issued.token());

        assertEquals("42", decoded.getSubject());
        assertEquals("STALL_STAFF", decoded.getClaimAsString("role"));
        assertNotNull(decoded.getId());
        assertEquals(issued.jti(), decoded.getId());
        assertEquals(LocalDateTime.of(2027, 1, 1, 12, 0, 0), issued.expiredAt());
        // 严格断言完整声明键集仅为 sub/role/jti/iat/exp，杜绝 openid/范围/启用态泄露
        assertEquals(Set.of("sub", "role", "jti", "iat", "exp"), decoded.getClaims().keySet());
        assertNull(decoded.getClaim("boundCanteenId"));
        assertNull(decoded.getClaim("boundStallId"));
        assertNull(decoded.getClaim("status"));
    }
}
