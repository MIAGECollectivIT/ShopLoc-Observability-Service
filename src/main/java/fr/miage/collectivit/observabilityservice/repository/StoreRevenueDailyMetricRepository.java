package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.StoreRevenueDailyMetric;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface StoreRevenueDailyMetricRepository
    extends JpaRepository<StoreRevenueDailyMetric, Long> {

  Optional<StoreRevenueDailyMetric> findByStoreUidAndMetricDateAndChannel(
      UUID storeUid, LocalDate metricDate, String channel);

  List<StoreRevenueDailyMetric> findByStoreUidAndMetricDateBetween(
      UUID storeUid, LocalDate from, LocalDate to);

  List<StoreRevenueDailyMetric> findByMetricDateBetween(LocalDate from, LocalDate to);
}
