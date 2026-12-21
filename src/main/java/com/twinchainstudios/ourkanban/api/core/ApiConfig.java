package com.twinchainstudios.ourkanban.api.core;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
@EnableScheduling
public class ApiConfig {

    /** Background jobs (exports, imports, duplication) and webhook deliveries. */
    @Bean(name = "apiJobExecutor")
    public ThreadPoolTaskExecutor apiJobExecutor() {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(2);
        ex.setMaxPoolSize(4);
        ex.setQueueCapacity(500);
        ex.setThreadNamePrefix("api-job-");
        ex.initialize();
        return ex;
    }

    /** Named "taskScheduler" so @Scheduled uses it rather than the STOMP broker's scheduler. */
    @Bean(name = "taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler s = new ThreadPoolTaskScheduler();
        s.setPoolSize(2);
        s.setThreadNamePrefix("api-sched-");
        s.initialize();
        return s;
    }
}
