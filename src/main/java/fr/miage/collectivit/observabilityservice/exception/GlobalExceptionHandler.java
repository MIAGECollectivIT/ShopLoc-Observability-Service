package fr.miage.collectivit.observabilityservice.exception;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Global exception handler for Observability Service REST endpoints conforming to RFC 7807 {@link
 * ProblemDetail}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final String PROBLEM_BASE_URL = "https://shop-loc.fr/errors/";

  @ExceptionHandler(StoreNotFoundException.class)
  public ProblemDetail handleStoreNotFound(StoreNotFoundException ex) {
    return buildProblem(HttpStatus.NOT_FOUND, "store-not-found", ex.getMessage());
  }

  @ExceptionHandler(StoreAccessDeniedException.class)
  public ProblemDetail handleAccessDenied(StoreAccessDeniedException ex) {
    return buildProblem(HttpStatus.FORBIDDEN, "forbidden", ex.getMessage());
  }

  @ExceptionHandler({IllegalArgumentException.class, MethodArgumentTypeMismatchException.class})
  public ProblemDetail handleBadRequest(Exception ex) {
    return buildProblem(HttpStatus.BAD_REQUEST, "bad-request", ex.getMessage());
  }

  private ProblemDetail buildProblem(HttpStatus status, String type, String message) {
    String detail = message != null ? message : status.getReasonPhrase();
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setType(URI.create(PROBLEM_BASE_URL + type));
    return problem;
  }
}
