package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.StoreGiftRedemptionDailyMetric;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface StoreGiftRedemptionDailyMetricRepository
    extends JpaRepository<StoreGiftRedemptionDailyMetric, Long> {

  Optional<StoreGiftRedemptionDailyMetric> findByStoreUidAndMetricDateAndGiftUid(
      UUID storeUid, LocalDate metricDate, UUID giftUid);

  List<StoreGiftRedemptionDailyMetric> findByStoreUidAndMetricDateBetween(
      UUID storeUid, LocalDate from, LocalDate to);

  List<StoreGiftRedemptionDailyMetric> findByMetricDateBetween(LocalDate from, LocalDate to);
}
