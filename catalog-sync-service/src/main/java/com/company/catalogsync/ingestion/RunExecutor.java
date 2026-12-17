package com.company.catalogsync.ingestion;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.integration.flow.IngestionFlow;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.service.RunService;

import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs accepted work in the background with bounded parallelism (default 4 runs per instance).
 * Triggers return 202 as soon as the run is open and this executor does the rest; uploads wait for it (uploads.sync-response).
 */
@Component
@Slf4j
public class RunExecutor {

    private final ThreadPoolTaskExecutor executor;
    private final IngestionFlow flow;
    private final RunService runService;

    public RunExecutor(IngestionFlow flow, RunService runService, CatalogSyncProperties props) {
        this.flow = flow;
        this.runService = runService;
        this.executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("run-");
        executor.setCorePoolSize(props.parallelPartners());
        executor.setMaxPoolSize(props.parallelPartners());
        executor.setQueueCapacity(200);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
    }

    /** Sends an opened run through the flow in the background. */
    public Future<?> submit(RunContext ctx) {
        return submit(ctx.runUuid(), () -> flow.process(ctx), () -> runService.fail(ctx, "REJECTED_BY_EXECUTOR",
                "Instance too busy to accept the run"));
    }

    /** Runs a task in the background; onRejected is called when the queue is full. */
    public Future<?> submit(String name, Runnable task, Runnable onRejected) {
        try {
            return executor.submit(() -> {
                MDC.put("runId", name);
                try {
                    task.run();
                } catch (RuntimeException e) {
                    log.error("Background task {} failed", name, e);
                } finally {
                    MDC.remove("runId");
                }
            });
        } catch (TaskRejectedException e) {
            onRejected.run();
            throw new BusinessException(503, "BUSY", "The service is busy; try again in a minute");
        }
    }

    /** Waits for a submitted task. False when it is still running after the timeout; it then continues in the background. */
    public boolean await(Future<?> task, Duration timeout) {
        try {
            task.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (TimeoutException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | CancellationException e) {
            return true;   // it ended; the run itself says how
        }
    }

    public void shutdown() {
        executor.shutdown();
    }
}
