package io.waybill.declarations.search;

import co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.concurrent.TimeUnit;
import org.apache.hc.client5.http.config.RequestConfig;
import org.springframework.boot.elasticsearch.autoconfigure.ElasticsearchProperties;
import org.springframework.boot.elasticsearch.autoconfigure.Rest5ClientBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class SearchConfiguration {

    /**
     * Spring's socket timeout does not end a request on a connection that is already open: with a
     * frozen Elasticsearch it would wait forever.
     */
    @Bean
    Rest5ClientBuilderCustomizer responseTimeout(ElasticsearchProperties properties) {
        return new Rest5ClientBuilderCustomizer() {
            @Override
            public void customize(Rest5ClientBuilder builder) {}

            @Override
            public void customize(RequestConfig.Builder request) {
                request.setResponseTimeout(
                        properties.getSocketTimeout().toMillis(), TimeUnit.MILLISECONDS);
            }
        };
    }

    @Bean
    MeterBinder searchQueueAge(SearchQueue queue) {
        return registry ->
                Gauge.builder("waybill.search.queue.age", queue, SearchQueue::age)
                        .baseUnit("seconds")
                        .register(registry);
    }
}
