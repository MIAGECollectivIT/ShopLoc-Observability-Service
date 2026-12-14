package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.StorePointsDailyMetric;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface StorePointsDailyMetricRepository
    extends JpaRepository<StorePointsDailyMetric, Long> {

  Optional<StorePointsDailyMetric> findByStoreUidAndMetricDateAndSourceType(
      UUID storeUid, LocalDate metricDate, String sourceType);

  List<StorePointsDailyMetric> findByStoreUidInAndMetricDateBetween(
      Collection<UUID> storeUids, LocalDate from, LocalDate to);

  List<StorePointsDailyMetric> findByMetricDateBetween(LocalDate from, LocalDate to);

  void deleteByMetricDateBetween(LocalDate from, LocalDate to);
}
