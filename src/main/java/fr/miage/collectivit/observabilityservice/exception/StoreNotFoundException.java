package fr.miage.collectivit.observabilityservice.exception;

import java.util.UUID;

public class StoreNotFoundException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  public StoreNotFoundException(UUID storeUid) {
    super("Commerce introuvable : " + storeUid);
  }
}
