package com.xiaomi.job;

import com.xiaomi.service.SlaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 定时任务调度器：单线程、守护线程，每 60 秒执行一次。
 * M5 起每分钟做一次 SLA 扫描（FR-S-01）：剩余 ≤20% 预警、超时升级，每档每单只通知一次。
 */
public final class JobScheduler {

    private static final Logger log = LoggerFactory.getLogger(JobScheduler.class);

    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "mi-job");
        thread.setDaemon(true);
        return thread;
    });

    private final AtomicReference<Instant> lastRun = new AtomicReference<>();
    private final SlaService slaService;

    public JobScheduler(SlaService slaService) {
        this.slaService = slaService;
    }

    public void start() {
        executor.scheduleAtFixedRate(this::tick, 0, 60, TimeUnit.SECONDS);
    }

    private void tick() {
        lastRun.set(Instant.now());
        try {
            slaService.scan();
        } catch (Exception e) {
            log.warn("SLA 扫描失败", e);
        }
    }

    public Instant lastRunAt() {
        return lastRun.get();
    }

    public void stop() {
        executor.shutdownNow();
    }
}
