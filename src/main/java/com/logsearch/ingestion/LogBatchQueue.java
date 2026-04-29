package com.logsearch.ingestion;

import com.logsearch.model.LogEntry;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 日志批量处理队列
 * 实现高性能的日志接收和批量处理，使用阻塞队列实现生产者-消费者模式
 * 支持高并发写入和批量消费
 */
@Slf4j
@Component
public class LogBatchQueue {

    /**
     * 日志队列，用于存储待处理的日志条目
     */
    private final BlockingQueue<LogEntry> logQueue;

    /**
     * 批量处理线程池
     */
    private final ExecutorService batchExecutor;

    /**
     * 调度线程池，用于定时批量处理
     */
    private final ScheduledExecutorService scheduler;

    /**
     * 日志处理回调函数
     */
    private Consumer<List<LogEntry>> logProcessor;

    /**
     * 已接收日志总数
     */
    @Getter
    private final AtomicLong totalReceived = new AtomicLong(0);

    /**
     * 已处理日志总数
     */
    @Getter
    private final AtomicLong totalProcessed = new AtomicLong(0);

    /**
     * 批量处理大小
     */
    @Value("${log.queue.batch-size:1000}")
    private int batchSize;

    /**
     * 队列容量
     */
    @Value("${log.queue.capacity:100000}")
    private int queueCapacity;

    /**
     * 批量处理超时时间（毫秒）
     */
    @Value("${log.queue.batch-timeout-ms:500}")
    private long batchTimeoutMs;

    /**
     * 处理线程数
     */
    @Value("${log.queue.thread-count:4}")
    private int threadCount;

    /**
     * 运行标志
     */
    private volatile boolean running = false;

    public LogBatchQueue() {
        this.logQueue = new LinkedBlockingQueue<>();
        this.batchExecutor = Executors.newFixedThreadPool(4);
        this.scheduler = Executors.newSingleThreadScheduledExecutor();
    }

    @PostConstruct
    public void init() {
        log.info("初始化日志批量处理队列，容量: {}, 批量大小: {}, 超时: {}ms",
                queueCapacity, batchSize, batchTimeoutMs);
        this.running = true;
        startBatchProcessor();
    }

    @PreDestroy
    public void shutdown() {
        log.info("关闭日志批量处理队列...");
        this.running = false;
        
        scheduler.shutdown();
        batchExecutor.shutdown();
        
        try {
            if (!batchExecutor.awaitTermination(10, TimeUnit.SECONDS)) {
                batchExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            batchExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        
        log.info("日志批量处理队列已关闭，共接收: {} 条，处理: {} 条",
                totalReceived.get(), totalProcessed.get());
    }

    /**
     * 设置日志处理器
     * @param processor 日志处理回调函数
     */
    public void setLogProcessor(Consumer<List<LogEntry>> processor) {
        this.logProcessor = processor;
    }

    /**
     * 提交单条日志到队列
     * @param logEntry 日志条目
     * @return 如果成功提交返回true，如果队列已满返回false
     */
    public boolean offer(LogEntry logEntry) {
        if (logEntry == null) {
            return false;
        }
        
        boolean offered = logQueue.offer(logEntry);
        if (offered) {
            totalReceived.incrementAndGet();
        } else {
            log.warn("日志队列已满，丢弃日志条目");
        }
        return offered;
    }

    /**
     * 提交单条日志到队列（阻塞方式）
     * @param logEntry 日志条目
     * @throws InterruptedException 如果被中断
     */
    public void put(LogEntry logEntry) throws InterruptedException {
        if (logEntry == null) {
            return;
        }
        
        logQueue.put(logEntry);
        totalReceived.incrementAndGet();
    }

    /**
     * 批量提交日志到队列
     * @param entries 日志条目列表
     * @return 成功提交的数量
     */
    public int offerAll(List<LogEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return 0;
        }
        
        int count = 0;
        for (LogEntry entry : entries) {
            if (offer(entry)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 获取队列当前大小
     * @return 队列大小
     */
    public int size() {
        return logQueue.size();
    }

    /**
     * 检查队列是否为空
     * @return 如果为空返回true
     */
    public boolean isEmpty() {
        return logQueue.isEmpty();
    }

    /**
     * 获取队列剩余容量
     * @return 剩余容量
     */
    public int remainingCapacity() {
        return logQueue.remainingCapacity();
    }

    /**
     * 启动批量处理器
     */
    private void startBatchProcessor() {
        scheduler.scheduleWithFixedDelay(
            this::processBatch,
            batchTimeoutMs,
            batchTimeoutMs,
            TimeUnit.MILLISECONDS
        );
        
        for (int i = 0; i < threadCount; i++) {
            batchExecutor.submit(this::processLoop);
        }
        
        log.info("批量处理器已启动，线程数: {}", threadCount);
    }

    /**
     * 处理循环
     */
    private void processLoop() {
        while (running) {
            try {
                List<LogEntry> batch = new ArrayList<>(batchSize);
                LogEntry first = logQueue.poll(1, TimeUnit.SECONDS);
                
                if (first != null) {
                    batch.add(first);
                    logQueue.drainTo(batch, batchSize - 1);
                    
                    processLogs(batch);
                }
            } catch (InterruptedException e) {
                if (!running) {
                    break;
                }
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                log.error("处理日志批时发生错误", e);
            }
        }
    }

    /**
     * 批量处理（定时触发，处理队列中剩余的日志）
     */
    private void processBatch() {
        if (!running || logQueue.isEmpty()) {
            return;
        }
        
        try {
            List<LogEntry> batch = new ArrayList<>(batchSize);
            logQueue.drainTo(batch, batchSize);
            
            if (!batch.isEmpty()) {
                processLogs(batch);
            }
        } catch (Exception e) {
            log.error("定时批量处理时发生错误", e);
        }
    }

    /**
     * 处理日志列表
     */
    private void processLogs(List<LogEntry> logs) {
        if (logs == null || logs.isEmpty()) {
            return;
        }
        
        if (logProcessor != null) {
            try {
                logProcessor.accept(logs);
                totalProcessed.addAndGet(logs.size());
                
                if (log.isDebugEnabled()) {
                    log.debug("已处理 {} 条日志", logs.size());
                }
            } catch (Exception e) {
                log.error("日志处理器执行失败", e);
            }
        } else {
            log.warn("未设置日志处理器，丢弃 {} 条日志", logs.size());
        }
    }

    /**
     * 获取队列状态
     * @return 队列状态信息
     */
    public QueueStatus getStatus() {
        return QueueStatus.builder()
            .queueSize(size())
            .remainingCapacity(remainingCapacity())
            .totalReceived(totalReceived.get())
            .totalProcessed(totalProcessed.get())
            .isRunning(running)
            .build();
    }

    /**
     * 队列状态类
     */
    @lombok.Builder
    @lombok.Data
    public static class QueueStatus {
        private int queueSize;
        private int remainingCapacity;
        private long totalReceived;
        private long totalProcessed;
        private boolean isRunning;
    }
}
