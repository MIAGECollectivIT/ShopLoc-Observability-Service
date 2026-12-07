package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.ProcessedLoyaltyEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ProcessedLoyaltyEventRepository
    extends JpaRepository<ProcessedLoyaltyEvent, String> {}
