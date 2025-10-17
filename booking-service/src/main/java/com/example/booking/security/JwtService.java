package com.example.booking.security;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;

@Service
@RequiredArgsConstructor
public class JwtService {

  @Value("${app.jwt.secret}")
  private String secret;

  private JwtEncoder encoder;

  @PostConstruct
  void init() {
    SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    NimbusJwsEncoder jwsEncoder = new NimbusJwsEncoder(new ImmutableSecret<>(key));
    this.encoder = jwsEncoder;
  }

  public String generateToken(String subject, List<String> roles, long ttlSeconds) {
    Instant now = Instant.now();
    JwtClaimsSet claims = JwtClaimsSet.builder()
        .issuer("booking-service")
        .issuedAt(now)
        .expiresAt(now.plusSeconds(ttlSeconds))
        .subject(subject)
        .claims(c -> c.putAll(Map.of("roles", roles)))
        .build();
    JwsHeader jwsHeader = JwsHeader.with(MacAlgorithm.HS256).build();
    return encoder.encode(JwtEncoderParameters.from(jwsHeader, claims)).getTokenValue();
  }
}