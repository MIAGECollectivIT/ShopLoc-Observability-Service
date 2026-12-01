package fr.miage.collectivit.observabilityservice.security;

import io.jsonwebtoken.Jwts;
import jakarta.annotation.PostConstruct;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Generates short-lived RS256 machine-to-machine JWT tokens (issuer shoploc-observability-service,
 * role SERVICE) for internal synchronization calls to Store and Loyalty services (SLE-63 /
 * SLE-312).
 */
@Slf4j
@Component
public class ServiceTokenProvider {

  private static final long TOKEN_VALIDITY_MS = 300_000L;
  private static final long TOKEN_REFRESH_MARGIN_MS = 30_000L;

  @Value("${application.security.jwt.private-key:}")
  private String privateKeyString;

  private PrivateKey privateKey;
  private volatile String cachedToken;
  private volatile long cachedTokenExpiresAt;

  @PostConstruct
  public void init() {
    if (privateKeyString != null && !privateKeyString.isBlank()) {
      parseRsaPrivateKey(privateKeyString);
    }
  }

  private void parseRsaPrivateKey(String rawKey) {
    try {
      String clean =
          rawKey
              .replace("-----BEGIN PRIVATE KEY-----", "")
              .replace("-----END PRIVATE KEY-----", "")
              .replaceAll("\\s+", "");
      byte[] decoded = Base64.getDecoder().decode(clean);
      KeyFactory keyFactory = KeyFactory.getInstance("RSA");
      this.privateKey = keyFactory.generatePrivate(new PKCS8EncodedKeySpec(decoded));
      if (log.isInfoEnabled()) {
        log.info("Observability ServiceTokenProvider initialized with RSA private key (RS256).");
      }
    } catch (IllegalArgumentException | GeneralSecurityException ex) {
      if (log.isWarnEnabled()) {
        log.warn(
            "Unable to initialize RSA private key for Observability ServiceTokenProvider: {}",
            ex.getMessage());
      }
    }
  }

  public synchronized String generateServiceToken() {
    long now = System.currentTimeMillis();
    if (cachedToken != null && now + TOKEN_REFRESH_MARGIN_MS < cachedTokenExpiresAt) {
      return cachedToken;
    }

    if (privateKey == null) {
      if (log.isWarnEnabled()) {
        log.warn("No RSA private key configured in ServiceTokenProvider; returning empty token");
      }
      return "";
    }

    long expiresAt = now + TOKEN_VALIDITY_MS;
    cachedToken =
        Jwts.builder()
            .id(UUID.randomUUID().toString())
            .subject("observability-service")
            .issuer("shoploc-observability-service")
            .issuedAt(new Date(now))
            .expiration(new Date(expiresAt))
            .claim("userId", "observability-service")
            .claim("email", "observability-service@shoploc.internal")
            .claim("role", "SERVICE")
            .signWith(privateKey, Jwts.SIG.RS256)
            .compact();
    cachedTokenExpiresAt = expiresAt;
    return cachedToken;
  }
}
