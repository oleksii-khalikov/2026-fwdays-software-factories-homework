package com.softwarefactory;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Бере завдання з черги, не більше {@code factory.max-parallel} одночасно. */
@Component
public class Worker {

    private static final Logger log = LoggerFactory.getLogger(Worker.class);

    private final TaskRepository tasks;
    private final TaskProcessor processor;
    private final FactoryProperties properties;
    private final Semaphore slots;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public Worker(TaskRepository tasks, TaskProcessor processor, FactoryProperties properties) {
        this.tasks = tasks;
        this.processor = processor;
        this.properties = properties;
        this.slots = new Semaphore(properties.maxParallel());
    }

    @PostConstruct
    void recover() {
        int count = tasks.requeueInterrupted();
        if (count > 0) {
            log.info("Повернуто в чергу після перезапуску: {}", count);
        }
    }

    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.SECONDS)
    public void startReadyTasks() {
        while (slots.tryAcquire()) {
            Optional<Task> task = Optional.empty();
            try {
                task = tasks.claimNext();
                task.ifPresent(claimed -> executor.execute(() -> run(claimed)));
            } finally {
                if (task.isEmpty()) {
                    slots.release();
                }
            }
            if (task.isEmpty()) {
                return;
            }
        }
    }

    /** Контейнери невдалих завдань лишаються для аналізу на {@code factory.failed-retention}. */
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    public void removeExpired() throws InterruptedException {
        for (Task task : tasks.failedBefore(properties.failedRetention())) {
            processor.cleanUp(task);
        }
    }

    @PreDestroy
    void stop() throws InterruptedException {
        executor.shutdownNow();
        executor.awaitTermination(20, TimeUnit.SECONDS);
    }

    private void run(Task task) {
        try {
            processor.process(task);
        } catch (InterruptedException e) {
            log.info("Завдання {} перервано, воно продовжиться після запуску фабрики", task.id());
        } finally {
            slots.release();
        }
    }
}
