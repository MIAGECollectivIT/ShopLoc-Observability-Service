package fr.miage.collectivit.observabilityservice.repository;

import fr.miage.collectivit.observabilityservice.entity.ProcessedObservabilityEvent;
import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ProcessedObservabilityEventRepository
    extends JpaRepository<ProcessedObservabilityEvent, String> {

  default Set<String> findExistingKeys(Collection<String> keys) {
    if (keys == null || keys.isEmpty()) {
      return Set.of();
    }
    return findAllById(keys).stream()
        .map(ProcessedObservabilityEvent::getEventKey)
        .collect(Collectors.toSet());
  }
}

