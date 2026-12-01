package fr.miage.collectivit.observabilityservice.exception;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

  @ExceptionHandler(StoreNotFoundException.class)
  public ResponseEntity<Map<String, Object>> handleStoreNotFound(StoreNotFoundException ex) {
    return buildError(HttpStatus.NOT_FOUND, "STORE_NOT_FOUND", ex.getMessage());
  }

  @ExceptionHandler(StoreAccessDeniedException.class)
  public ResponseEntity<Map<String, Object>> handleAccessDenied(StoreAccessDeniedException ex) {
    return buildError(HttpStatus.FORBIDDEN, "FORBIDDEN", ex.getMessage());
  }

  @ExceptionHandler({IllegalArgumentException.class, MethodArgumentTypeMismatchException.class})
  public ResponseEntity<Map<String, Object>> handleBadRequest(Exception ex) {
    return buildError(HttpStatus.BAD_REQUEST, "BAD_REQUEST", ex.getMessage());
  }

  private ResponseEntity<Map<String, Object>> buildError(
      HttpStatus status, String code, String message) {
    return ResponseEntity.status(status)
        .body(
            Map.of(
                "error",
                code,
                "message",
                message != null ? message : status.getReasonPhrase(),
                "timestamp",
                Instant.now().toString()));
  }
}
