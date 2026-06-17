package com.nanyong.id.config;

import com.nanyong.id.snowflake.SnowflakeIdGenerator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SnowflakeProperties.class)
public class IdConfig {

    @Bean
    public SnowflakeIdGenerator snowflakeIdGenerator(SnowflakeProperties props) {
        return new SnowflakeIdGenerator(
                props.getEpochMillis(),
                props.getDatacenterId(),
                props.getWorkerId(),
                System::currentTimeMillis);
    }
}
