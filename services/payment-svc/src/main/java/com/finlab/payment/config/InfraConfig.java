package com.finlab.payment.config;

import com.finlab.payment.adapter.GrpcLedgerClient;
import com.finlab.payment.adapter.GrpcRiskScorer;
import com.finlab.payment.adapter.NatsClient;
import com.finlab.payment.adapter.NatsEventPublisher;
import com.finlab.payment.grpc.OutboundHeadersInterceptor;
import com.finlab.payment.port.EventPublisher;
import com.finlab.payment.port.LedgerClient;
import com.finlab.payment.port.RiskScorer;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.micrometer.core.instrument.MeterRegistry;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class InfraConfig {

    @Bean
    AppConfig appConfig() {
        return AppConfig.fromEnv(System.getenv());
    }

    @Bean
    DataSource dataSource(AppConfig cfg) {
        HikariConfig hc = new HikariConfig();
        hc.setJdbcUrl(cfg.jdbcUrl());
        hc.setUsername(cfg.dbUser());
        hc.setPassword(cfg.dbPassword());
        hc.setMaximumPoolSize(10);
        hc.setInitializationFailTimeout(60_000);
        return new HikariDataSource(hc);
    }

    @Bean(destroyMethod = "close")
    NatsClient natsClient(AppConfig cfg) throws Exception {
        return NatsClient.connect(cfg.natsUrl());
    }

    @Bean
    EventPublisher eventPublisher(NatsClient nats, MeterRegistry metrics) {
        return new NatsEventPublisher(nats, metrics);
    }

    @Bean(destroyMethod = "shutdown")
    ManagedChannel fraudChannel(AppConfig cfg) {
        return channel(cfg.fraudAddr(), cfg.internalToken());
    }

    @Bean(destroyMethod = "shutdown")
    ManagedChannel walletChannel(AppConfig cfg) {
        return channel(cfg.walletAddr(), cfg.internalToken());
    }

    @Bean
    RiskScorer riskScorer(ManagedChannel fraudChannel) {
        return new GrpcRiskScorer(fraudChannel);
    }

    @Bean
    LedgerClient ledgerClient(ManagedChannel walletChannel) {
        return new GrpcLedgerClient(walletChannel);
    }

    private static ManagedChannel channel(String target, String token) {
        return ManagedChannelBuilder.forTarget(target).usePlaintext()
                .intercept(new OutboundHeadersInterceptor(token)).build();
    }
}
