package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.StoreVfpSegmentDailyMetric;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface StoreVfpSegmentDailyMetricRepository
    extends JpaRepository<StoreVfpSegmentDailyMetric, Long> {

  Optional<StoreVfpSegmentDailyMetric> findByStoreUidAndMetricDateAndVfpStatusAndChannel(
      UUID storeUid, LocalDate metricDate, String vfpStatus, String channel);

  List<StoreVfpSegmentDailyMetric> findByMetricDateBetween(LocalDate from, LocalDate to);
}

