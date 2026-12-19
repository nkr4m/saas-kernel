package io.saaskernel.worker.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.saaskernel.core.metering.UsageEvent;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

@EnableKafka
@Configuration
public class KafkaConsumerConfig {

    @Bean
    public NewTopic usageEventsTopic(WorkerProperties props) {
        return TopicBuilder.name(props.getTopic())
                .partitions(props.getPartitions())
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic usageEventsDltTopic(WorkerProperties props) {
        return TopicBuilder.name(props.getDltTopic())
                .partitions(1)
                .replicas(1)
                .build();
    }

    @Bean
    public ConsumerFactory<String, UsageEvent> usageEventConsumerFactory(
            KafkaProperties kafkaProperties,
            ObjectProvider<SslBundles> sslBundles) {
        Map<String, Object> props = new HashMap<>(
                kafkaProperties.buildConsumerProperties(sslBundles.getIfAvailable()));
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);

        ObjectMapper mapper = JsonMapper.builder()
                .findAndAddModules()
                .build();

        JsonDeserializer<UsageEvent> jsonDeserializer =
                new JsonDeserializer<>(UsageEvent.class, mapper, false);
        jsonDeserializer.addTrustedPackages("io.saaskernel.core.metering");

        return new DefaultKafkaConsumerFactory<>(
                props,
                new ErrorHandlingDeserializer<>(new StringDeserializer()),
                new ErrorHandlingDeserializer<>(jsonDeserializer)
        );
    }

    @Bean
    public CommonErrorHandler kafkaErrorHandler(KafkaProperties kafkaProperties,
                                                ObjectProvider<SslBundles> sslBundles,
                                                WorkerProperties props) {
        SslBundles bundles = sslBundles.getIfAvailable();

        Map<String, Object> byteProps = new HashMap<>(kafkaProperties.buildProducerProperties(bundles));
        byteProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        byteProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
        KafkaTemplate<Object, Object> byteTemplate =
                new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(byteProps));

        Map<String, Object> jsonProps = new HashMap<>(kafkaProperties.buildProducerProperties(bundles));
        jsonProps.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        jsonProps.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        jsonProps.put(JsonSerializer.ADD_TYPE_INFO_HEADERS, false);
        KafkaTemplate<Object, Object> jsonTemplate =
                new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(jsonProps));

        Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
        templates.put(byte[].class, byteTemplate);
        templates.put(Object.class, jsonTemplate);

        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                templates,
                (record, ex) -> new TopicPartition(props.getDltTopic(), -1)
        );

        DefaultErrorHandler errorHandler = new DefaultErrorHandler(
                recoverer,
                new FixedBackOff(props.getRetryBackoffMs(), props.getMaxRetryAttempts())
        );
        errorHandler.addNotRetryableExceptions(
                IllegalArgumentException.class,
                DataIntegrityViolationException.class
        );
        return errorHandler;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, UsageEvent> kafkaListenerContainerFactory(
            ConsumerFactory<String, UsageEvent> consumerFactory,
            CommonErrorHandler kafkaErrorHandler,
            WorkerProperties props) {
        ConcurrentKafkaListenerContainerFactory<String, UsageEvent> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setConcurrency(props.getConcurrency());
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setCommonErrorHandler(kafkaErrorHandler);
        return factory;
    }
}