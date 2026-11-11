package com.haazy.org.backend.notification.service;

import com.haazy.org.backend.notification.config.PushProperties;

import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.*;

@Service
@Slf4j
public class PushDispatcher {
    private final PushQueue queue;
    private final PushSender sender;
    private final PushProperties properties;
    private final ExecutorService pool;
    private final Semaphore permits;

    public PushDispatcher(PushQueue queue, PushSender sender, PushProperties properties) {
        this.queue = queue;
        this.sender = sender;
        this.properties = properties;
        pool = Executors.newFixedThreadPool(properties.getParallelism());
        permits = new Semaphore(properties.getParallelism());
    }

    @Scheduled(
            fixedDelayString = "${app.push.poll-delay-ms:1000}",
            initialDelayString = "${app.push.poll-initial-delay-ms:10000}")
    public void poll() {
        if (!properties.isEnabled()) return;
        for (int slot = 0; slot < properties.getParallelism() && permits.tryAcquire(); slot++) {
            try {
                var work = queue.claim();
                if (work.isEmpty()) {
                    permits.release();
                    break;
                }
                pool.execute(
                        () -> {
                            try {
                                dispatch(work.get());
                            } catch (RuntimeException failure) {
                                log.warn(
                                        "Push delivery {} will resume after its lease",
                                        work.get().id());
                            } finally {
                                permits.release();
                            }
                        });
            } catch (RuntimeException failure) {
                permits.release();
                log.warn("Push polling deferred");
                break;
            }
        }
    }

    public boolean dispatchOne() {
        if (!properties.isEnabled()) return false;
        var work = queue.claim();
        if (work.isEmpty()) return false;
        dispatch(work.get());
        return true;
    }

    private void dispatch(PushQueue.Work work) {
        if (!queue.stillEligible(work)) {
            queue.skip(work);
            return;
        }
        PushSender.Result result;
        try {
            result = sender.send(work.message(), work.token());
        } catch (RuntimeException e) {
            result = PushSender.Result.retry("TRANSPORT", Duration.ofMinutes(1));
        }
        queue.complete(work, result);
    }

    @PreDestroy
    public void close() {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(20, TimeUnit.SECONDS)) pool.shutdownNow();
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
