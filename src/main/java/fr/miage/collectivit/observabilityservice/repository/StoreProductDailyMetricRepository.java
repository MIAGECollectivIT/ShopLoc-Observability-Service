package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.StoreProductDailyMetric;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface StoreProductDailyMetricRepository
    extends JpaRepository<StoreProductDailyMetric, Long> {

  Optional<StoreProductDailyMetric> findByStoreUidAndMetricDateAndProductName(
      UUID storeUid, LocalDate metricDate, String productName);

  List<StoreProductDailyMetric> findByMetricDateBetween(LocalDate from, LocalDate to);
}

