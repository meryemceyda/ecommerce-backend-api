package com.meryem.ecommerce;

import com.meryem.ecommerce.config.JwtConfig;
import com.meryem.ecommerce.service.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;

import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class JwtConfigTest {

    @Test
    void restrictsAlgorithmEvenWhenBothTokensUseTheSameKey() {
        byte[] bytes = new byte[64];
        new SecureRandom().nextBytes(bytes);
        var key = new SecretKeySpec(bytes, "HmacSHA256");
        JwtConfig config = new JwtConfig();
        var encoder = config.jwtEncoder(key);
        var decoder = config.jwtDecoder(key);
        var claims = JwtClaimsSet.builder().subject("1").issuer(JwtConfig.ISSUER)
                .claim("role", "USER").expiresAt(Instant.now().plusSeconds(60)).build();

        String valid = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        String unsupported = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS384).build(), claims)).getTokenValue();

        assertEquals("1", decoder.decode(valid).getSubject());
        assertThrows(JwtException.class, () -> decoder.decode(unsupported));
    }

    @Test
    void rejectsInvalidSecretAndNonPositiveExpirationAtStartup() {
        JwtConfig config = new JwtConfig();
        String invalid = "test-only invalid Base64 !";
        var malformed = assertThrows(IllegalArgumentException.class, () -> config.jwtSecretKey(invalid));
        assertFalse(malformed.getMessage().contains(invalid));
        String shortKey = Base64.getEncoder().encodeToString(new byte[31]);
        assertThrows(IllegalArgumentException.class, () -> config.jwtSecretKey(shortKey));
        JwtEncoder encoder = mock(JwtEncoder.class);
        assertThrows(IllegalArgumentException.class, () -> new JwtService(encoder, 0));
        assertThrows(IllegalArgumentException.class, () -> new JwtService(encoder, -1000));
    }
}
