package fr.miage.collectivit.observabilityservice.exception;

public class StoreAccessDeniedException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  public StoreAccessDeniedException(String message) {
    super(message);
  }
}
