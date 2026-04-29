package com.tools.datamigration.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Configures Spring MVC async support for large streaming responses (CSV exports).
 *
 * <p>Without this, Spring uses a default task executor that may reject tasks
 * or impose response-size limits that cut off multi-lakh row CSV downloads.
 */
@Configuration
public class AsyncConfig implements WebMvcConfigurer {

    private final ServerProperties serverProperties;

    public AsyncConfig(ServerProperties serverProperties) {
        this.serverProperties = serverProperties;
    }

    /**
     * Dedicated thread pool for streaming response tasks.
     * CoreSize=2 keeps idle threads low; MaxSize=10 allows burst parallelism.
     */
    @Bean(name = "exportTaskExecutor")
    public AsyncTaskExecutor exportTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(serverProperties.getAsyncCorePoolSize());
        executor.setMaxPoolSize(serverProperties.getAsyncMaxPoolSize());
        executor.setQueueCapacity(serverProperties.getAsyncQueueCapacity());
        executor.setThreadNamePrefix("csv-export-");
        executor.initialize();
        return executor;
    }

    /**
     * Wires the export executor into Spring MVC's async support and disables
     * the default timeout so large downloads are never cut mid-stream.
     */
    @Override
    public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
        configurer.setTaskExecutor(exportTaskExecutor());
        configurer.setDefaultTimeout(-1); // no timeout — controlled per-request or by Tomcat
    }

    /**
     * Dedicated thread pool for asynchronous migration jobs (Phase 1).
     * Sized larger than the export pool because migrations are long-running.
     */
    @Bean(name = "migrationTaskExecutor")
    public AsyncTaskExecutor migrationTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(serverProperties.getMigrationAsyncCorePoolSize());
        executor.setMaxPoolSize(serverProperties.getMigrationAsyncMaxPoolSize());
        executor.setQueueCapacity(serverProperties.getMigrationAsyncQueueCapacity());
        executor.setThreadNamePrefix("migration-job-");
        executor.initialize();
        return executor;
    }
}
