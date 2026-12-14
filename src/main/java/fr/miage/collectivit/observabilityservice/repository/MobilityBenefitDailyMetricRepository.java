package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.MobilityBenefitDailyMetric;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MobilityBenefitDailyMetricRepository
    extends JpaRepository<MobilityBenefitDailyMetric, Long> {

  Optional<MobilityBenefitDailyMetric> findByMetricDateAndBenefitType(
      LocalDate metricDate, String benefitType);

  List<MobilityBenefitDailyMetric> findByMetricDateBetween(LocalDate from, LocalDate to);
}

