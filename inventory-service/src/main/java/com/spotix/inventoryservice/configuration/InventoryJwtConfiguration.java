package com.spotix.inventoryservice.configuration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Configuration
public class InventoryJwtConfiguration {
    @Bean
    JwtDecoder inventoryJwtDecoder(@Value("${inventory.jwt.public-key}") String location,
                                    ResourceLoader resources) throws IOException {
        if (location.isBlank()) {
            return token -> { throw new BadJwtException("Inventory admin JWT verification is not configured"); };
        }
        try (var input = resources.getResource(location).getInputStream()) {
            var key = RsaKeyConverters.x509().convert(input);
            if (key == null || key.getModulus().bitLength() < 2048) {
                throw new IllegalArgumentException("Inventory JWT public key must be RSA with at least 2048 bits");
            }
            var decoder = NimbusJwtDecoder.withPublicKey(key).build();
            decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                    new JwtTimestampValidator(Duration.ZERO), new JwtIssuerValidator("spotix-auth"),
                    InventoryJwtConfiguration::validateClaims));
            return decoder;
        }
    }

    private static OAuth2TokenValidatorResult validateClaims(Jwt jwt) {
        try {
            UUID.fromString(jwt.getSubject());
            if (jwt.getExpiresAt() != null && jwt.getIssuedAt() != null
                    && jwt.getAudience().contains("spotix-api")
                    && jwt.getClaims().get("roles") instanceof List<?> roles && !roles.isEmpty()
                    && roles.stream().allMatch(role -> "USER".equals(role) || "ADMIN".equals(role))) {
                return OAuth2TokenValidatorResult.success();
            }
        } catch (RuntimeException exception) {
            return invalidClaims();
        }
        return invalidClaims();
    }

    private static OAuth2TokenValidatorResult invalidClaims() {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid JWT claims", null));
    }
}
