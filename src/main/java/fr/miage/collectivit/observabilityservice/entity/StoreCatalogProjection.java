package fr.miage.collectivit.observabilityservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Local projection of store reference metadata synchronized from Store Service (SLE-63 / SLE-312).
 * Only retains non-sensitive category/status/ownership fields required for sector grouping and
 * merchant authorization.
 */
@Entity
@Table(name = "store_catalog_projection")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StoreCatalogProjection {

  public static final String STATUS_ACTIVE = "ACTIVE";
  public static final String STATUS_REVOKED = "REVOKED";

  @Id
  @Column(name = "store_uid", nullable = false, updatable = false)
  private UUID storeUid;

  @Column(name = "store_name", length = 255)
  private String storeName;

  @Column(name = "category", nullable = false, length = 255)
  private String category;

  @Column(name = "status", nullable = false, length = 20)
  private String status;

  @Column(name = "owner_uid")
  private UUID ownerUid;

  @Column(name = "synced_at", nullable = false)
  private Instant syncedAt;

  public boolean isActive() {
    return STATUS_ACTIVE.equalsIgnoreCase(this.status);
  }
}
