package fr.miage.collectivit.observabilityservice.config;

import fr.miage.collectivit.observabilityservice.event.GiftRedeemedEvent;
import fr.miage.collectivit.observabilityservice.event.LoyaltyPointsMovementEvent;
import fr.miage.collectivit.observabilityservice.event.OrderPaidEvent;
import fr.miage.collectivit.observabilityservice.event.PhysicalPaymentEvent;
import java.util.HashMap;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;

/**
 * Explicit Spring Kafka consumer configuration for Spring Boot 4 (SLE-63 / SLE-62). Enables
 * {@code @KafkaListener} batch consumption with exponential backoff and Dead Letter Topic (DLT)
 * recovery.
 */
@EnableKafka
@Configuration
@SuppressWarnings("PMD.TooManyMethods")
public class KafkaConsumerConfig {

  private static final int CONSUMER_CONCURRENCY = 4;
  private static final int MAX_POLL_RECORDS = 500;
  private static final int MAX_RETRIES = 4;
  private static final long INITIAL_BACKOFF_MS = 1_000L;
  private static final double BACKOFF_MULTIPLIER = 2.0;
  private static final long MAX_BACKOFF_MS = 15_000L;

  @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
  private String bootstrapServers;

  @Value("${spring.kafka.consumer.group-id:observability-service-group}")
  private String groupId;

  @Value("${spring.kafka.consumer.auto-offset-reset:earliest}")
  private String autoOffsetReset;

  @Value("${spring.kafka.listener.auto-startup:true}")
  private boolean autoStartup;

  @Autowired(required = false)
  private KafkaTemplate<Object, Object> kafkaTemplate;

  @Bean
  @ConditionalOnMissingBean
  public ConsumerFactory<String, LoyaltyPointsMovementEvent> consumerFactory() {
    return createConsumerFactory(LoyaltyPointsMovementEvent.class);
  }

  @Bean
  @ConditionalOnMissingBean(name = "kafkaListenerContainerFactory")
  public ConcurrentKafkaListenerContainerFactory<String, LoyaltyPointsMovementEvent>
      kafkaListenerContainerFactory(
          ConsumerFactory<String, LoyaltyPointsMovementEvent> consumerFactory) {
    return createBatchFactory(consumerFactory);
  }

  @Bean
  public ConcurrentKafkaListenerContainerFactory<String, OrderPaidEvent>
      orderPaidListenerContainerFactory() {
    return createBatchFactory(createConsumerFactory(OrderPaidEvent.class));
  }

  @Bean
  public ConcurrentKafkaListenerContainerFactory<String, PhysicalPaymentEvent>
      physicalPaymentListenerContainerFactory() {
    return createBatchFactory(createConsumerFactory(PhysicalPaymentEvent.class));
  }

  @Bean
  public ConcurrentKafkaListenerContainerFactory<String, GiftRedeemedEvent>
      giftRedemptionListenerContainerFactory() {
    return createBatchFactory(createConsumerFactory(GiftRedeemedEvent.class));
  }

  private <T> ConsumerFactory<String, T> createConsumerFactory(Class<T> eventClass) {
    Map<String, Object> props = new HashMap<>();
    props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
    props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
    props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, autoOffsetReset);
    props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, MAX_POLL_RECORDS);
    props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
    props.put(ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, StringDeserializer.class.getName());
    props.put(
        ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS,
        JacksonJsonDeserializer.class.getName());
    props.put(JacksonJsonDeserializer.VALUE_DEFAULT_TYPE, eventClass.getName());
    props.put(JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS, false);
    props.put(
        JacksonJsonDeserializer.TRUSTED_PACKAGES,
        "fr.miage.collectivit.observabilityservice.event,java.util,java.lang");
    return new DefaultKafkaConsumerFactory<>(props);
  }

  private <T> ConcurrentKafkaListenerContainerFactory<String, T> createBatchFactory(
      ConsumerFactory<String, T> consumerFactory) {
    ConcurrentKafkaListenerContainerFactory<String, T> factory =
        new ConcurrentKafkaListenerContainerFactory<>();
    factory.setConsumerFactory(consumerFactory);
    factory.setAutoStartup(autoStartup);
    factory.setBatchListener(true);
    factory.setConcurrency(CONSUMER_CONCURRENCY);

    ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(MAX_RETRIES);
    backOff.setInitialInterval(INITIAL_BACKOFF_MS);
    backOff.setMultiplier(BACKOFF_MULTIPLIER);
    backOff.setMaxInterval(MAX_BACKOFF_MS);

    DefaultErrorHandler errorHandler =
        kafkaTemplate != null
            ? new DefaultErrorHandler(new DeadLetterPublishingRecoverer(kafkaTemplate), backOff)
            : new DefaultErrorHandler(backOff);
    errorHandler.addNotRetryableExceptions(
        IllegalArgumentException.class, DeserializationException.class);
    factory.setCommonErrorHandler(errorHandler);
    return factory;
  }
}
