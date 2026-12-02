package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.StoreCatalogProjection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface StoreCatalogProjectionRepository
    extends JpaRepository<StoreCatalogProjection, UUID> {

  List<StoreCatalogProjection> findByCategoryIgnoreCaseAndStatusIgnoreCase(
      String category, String status);

  List<StoreCatalogProjection> findByStatusIgnoreCase(String status);
}
