package com.retailhigh.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Configuration
@EnableConfigurationProperties({
        JwtProperties.class,
        BootstrapAdminProperties.class,
        CursorProperties.class,
        SearchSyncProperties.class
})
public class TimeConfig {

    public static final ZoneId ASIA_KOLKATA = ZoneId.of("Asia/Kolkata");

    @Bean
    public Clock systemUtcClock() {
        return Clock.systemUTC();
    }

    public static String formatIst(java.time.Instant instant) {
        return OffsetDateTime.ofInstant(instant, ASIA_KOLKATA)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }
}
