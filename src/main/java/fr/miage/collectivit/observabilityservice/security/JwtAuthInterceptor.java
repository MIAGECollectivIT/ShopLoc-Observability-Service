package fr.miage.collectivit.observabilityservice.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
@RequiredArgsConstructor
public class JwtAuthInterceptor implements HandlerInterceptor {

  public static final String AUTH_HEADER = "Authorization";
  public static final String TOKEN_PREFIX = "Bearer ";

  public static final String ATTR_USER_ID = "authenticatedUserId";
  public static final String ATTR_USER_EMAIL = "authenticatedUserEmail";
  public static final String ATTR_USER_ROLE = "authenticatedUserRole";
  public static final String ATTR_CLAIMS = "jwtClaims";

  private static final String METHOD_OPTIONS = "OPTIONS";
  private static final Set<String> PUBLIC_EXACT_PATHS =
      Set.of("/swagger-ui.html", "/error", "/actuator/health", "/actuator/info");
  private static final String DOCS_PREFIX = "/v3/api-docs";
  private static final String SWAGGER_PREFIX = "/swagger-ui";
  private static final String ACTUATOR_HEALTH_PREFIX = "/actuator/health/";

  private final JwtValidatorService jwtValidatorService;

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
      throws IOException {
    if (METHOD_OPTIONS.equalsIgnoreCase(request.getMethod())) {
      return true;
    }

    String path = request.getRequestURI();
    if (isWhitelisted(path)) {
      return true;
    }

    String token = extractBearerToken(request, response);
    if (token == null) {
      return false;
    }

    Optional<Claims> claimsOpt = validateToken(token, response);
    if (claimsOpt.isEmpty()) {
      return false;
    }

    Claims claims = claimsOpt.get();
    String userRole = jwtValidatorService.extractRole(claims);
    request.setAttribute(ATTR_USER_ID, claims.get("userId", String.class));
    request.setAttribute(ATTR_USER_EMAIL, claims.get("email", String.class));
    request.setAttribute(ATTR_USER_ROLE, userRole);
    request.setAttribute(ATTR_CLAIMS, claims);

    if (path.startsWith("/actuator/") && !"ADMIN".equalsIgnoreCase(userRole)) {
      response.sendError(
          HttpServletResponse.SC_FORBIDDEN,
          "Accès refusé : rôle administrateur requis pour les endpoints Actuator.");
      return false;
    }

    return checkRequiredRoles(handler, userRole, response);
  }

  private String extractBearerToken(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    String authHeader = request.getHeader(AUTH_HEADER);
    if (authHeader == null
        || !authHeader.regionMatches(true, 0, TOKEN_PREFIX, 0, TOKEN_PREFIX.length())) {
      response.sendError(
          HttpServletResponse.SC_UNAUTHORIZED,
          "En-tête d'autorisation manquant ou invalide. Un jeton Bearer JWT est requis.");
      return null;
    }

    String token = authHeader.substring(TOKEN_PREFIX.length()).trim();
    if (token.isEmpty()) {
      response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Jeton JWT vide ou manquant.");
      return null;
    }
    return token;
  }

  private Optional<Claims> validateToken(String token, HttpServletResponse response)
      throws IOException {
    try {
      return Optional.of(jwtValidatorService.validateAndExtractClaims(token));
    } catch (JwtException | IllegalArgumentException | SecurityException ex) {
      response.sendError(
          HttpServletResponse.SC_UNAUTHORIZED,
          "Jeton d'authentification invalide ou expiré : " + ex.getMessage());
      return Optional.empty();
    }
  }

  private boolean checkRequiredRoles(Object handler, String userRole, HttpServletResponse response)
      throws IOException {
    if (!(handler instanceof HandlerMethod handlerMethod)) {
      return true;
    }
    RequiresRole requiresRole = handlerMethod.getMethodAnnotation(RequiresRole.class);
    if (requiresRole == null) {
      requiresRole = handlerMethod.getBeanType().getAnnotation(RequiresRole.class);
    }
    if (requiresRole == null || requiresRole.value().length == 0) {
      return true;
    }

    boolean allowed =
        Arrays.stream(requiresRole.value()).anyMatch(role -> role.equalsIgnoreCase(userRole));
    if (!allowed) {
      response.sendError(
          HttpServletResponse.SC_FORBIDDEN,
          "Accès refusé : rôle insuffisant pour accéder à cette ressource.");
      return false;
    }
    return true;
  }

  private boolean isWhitelisted(String path) {
    if (PUBLIC_EXACT_PATHS.contains(path)) {
      return true;
    }
    return path.startsWith(DOCS_PREFIX)
        || path.startsWith(SWAGGER_PREFIX)
        || path.startsWith(ACTUATOR_HEALTH_PREFIX);
  }
}
