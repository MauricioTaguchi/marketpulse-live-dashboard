package com.mauricio.marketpulse.config;

import com.mauricio.marketpulse.marketdata.application.MarketEventHandler;
import com.mauricio.marketpulse.marketdata.infrastructure.binance.BinanceMarketDataSource;
import com.mauricio.marketpulse.marketdata.infrastructure.binance.BinanceMessageMapper;
import com.mauricio.marketpulse.observability.MarketMetrics;
import com.mauricio.marketpulse.observability.SystemStatusService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MarketPulseWiringTest {

    private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
            .withUserConfiguration(WiringConfiguration.class);

    @Test
    void loadsWebSocketSchedulersAndBinanceSource() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(WebSocketConfig.class);
            assertThat(context).hasSingleBean(BinanceMarketDataSource.class);
            assertThat(context).hasBean("messageBrokerTaskScheduler");
            assertThat(context).hasBean("stompHeartbeatTaskScheduler");
        });
    }

    @Configuration(proxyBeanMethods = false)
    @Import({WebSocketConfig.class, BinanceMarketDataSource.class})
    static class WiringConfiguration {

        @Bean
        MarketPulseProperties marketPulseProperties() {
            return new MarketPulseProperties();
        }

        @Bean
        StompSubscriptionGuard stompSubscriptionGuard(MarketPulseProperties properties) {
            return new StompSubscriptionGuard(properties);
        }

        @Bean
        BinanceMessageMapper binanceMessageMapper() {
            return mock(BinanceMessageMapper.class);
        }

        @Bean
        MarketEventHandler marketEventHandler() {
            return mock(MarketEventHandler.class);
        }

        @Bean
        SystemStatusService systemStatusService() {
            return mock(SystemStatusService.class);
        }

        @Bean
        MarketMetrics marketMetrics() {
            return mock(MarketMetrics.class);
        }
    }
}
