package com.logsearch.index;

import com.logsearch.ingestion.LogBatchQueue;
import com.logsearch.ingestion.LogIngestionService;
import com.logsearch.model.LogEntry;
import lombok.extern.slf4j.Slf4j;
import org.apache.lucene.index.IndexNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 索引服务
 * 负责将日志从队列中消费并构建索引
 * 协调日志接入和索引构建之间的流程
 */
@Slf4j
@Service
public class IndexService {

    @Autowired
    private LuceneIndexManager luceneIndexManager;

    @Autowired
    private LogBatchQueue logBatchQueue;

    /**
     * 索引线程池
     */
    private final ExecutorService indexExecutor;

    /**
     * 运行标志
     */
    private volatile boolean running = false;

    /**
     * 已索引日志总数
     */
    private final AtomicLong totalIndexed = new AtomicLong(0);

    /**
     * 索引失败总数
     */
    private final AtomicLong totalFailed = new AtomicLong(0);

    /**
     * 自动提交间隔（毫秒）
     */
    @Value("${log.index.auto-commit-interval-ms:10000}")
    private long autoCommitIntervalMs;

    /**
     * 索引线程数
     */
    @Value("${log.index.thread-count:2}")
    private int indexThreadCount;

    public IndexService() {
        this.indexExecutor = Executors.newFixedThreadPool(2);
    }

    @PostConstruct
    public void init() {
        log.info("初始化索引服务，线程数: {}", indexThreadCount);
        
        logBatchQueue.setLogProcessor(this::indexBatch);
        
        this.running = true;
        
        log.info("索引服务初始化完成");
    }

    @PreDestroy
    public void shutdown() {
        log.info("关闭索引服务...");
        
        this.running = false;
        
        indexExecutor.shutdown();
        
        try {
            commit();
        } catch (Exception e) {
            log.error("关闭时提交索引失败", e);
        }
        
        log.info("索引服务已关闭，共索引: {} 条，失败: {} 条",
                totalIndexed.get(), totalFailed.get());
    }

    /**
     * 索引单个日志条目
     * @param entry 日志条目
     */
    public void index(LogEntry entry) {
        if (entry == null) {
            return;
        }
        
        try {
            luceneIndexManager.indexLog(entry);
            totalIndexed.incrementAndGet();
            
            if (log.isDebugEnabled()) {
                log.debug("索引日志: {}", entry.getId());
            }
        } catch (IOException e) {
            totalFailed.incrementAndGet();
            log.error("索引日志失败: {}", entry.getId(), e);
        }
    }

    /**
     * 批量索引日志
     * @param entries 日志条目列表
     */
    public void indexBatch(List<LogEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        
        try {
            luceneIndexManager.indexLogs(entries);
            totalIndexed.addAndGet(entries.size());
            
            log.info("批量索引完成，共 {} 条日志", entries.size());
        } catch (IOException e) {
            totalFailed.addAndGet(entries.size());
            log.error("批量索引失败", e);
        }
    }

    /**
     * 提交所有挂起的更改
     */
    public void commit() {
        try {
            luceneIndexManager.commit();
            log.info("索引提交完成");
        } catch (IOException e) {
            log.error("索引提交失败", e);
        }
    }

    /**
     * 定时自动提交索引
     */
    @Scheduled(fixedRateString = "${log.index.auto-commit-interval-ms:10000}")
    public void autoCommit() {
        if (!running) {
            return;
        }
        
        try {
            commit();
        } catch (Exception e) {
            log.error("自动提交索引失败", e);
        }
    }

    /**
     * 删除指定ID的日志
     * @param id 日志ID
     */
    public void deleteLog(String id) {
        if (id == null) {
            return;
        }
        
        try {
            luceneIndexManager.deleteLog(id);
            log.info("删除日志: {}", id);
        } catch (IOException e) {
            log.error("删除日志失败: {}", id, e);
        }
    }

    /**
     * 获取索引服务状态
     * @return 状态信息
     */
    public IndexServiceStatus getStatus() {
        LuceneIndexManager.IndexStats indexStats = luceneIndexManager.getStats();
        
        return IndexServiceStatus.builder()
            .totalIndexed(totalIndexed.get())
            .totalFailed(totalFailed.get())
            .indexStats(indexStats)
            .isRunning(running)
            .build();
    }

    /**
     * 重置统计信息
     */
    public void resetStats() {
        totalIndexed.set(0);
        totalFailed.set(0);
        log.info("索引服务统计已重置");
    }

    /**
     * 索引服务状态类
     */
    @lombok.Builder
    @lombok.Data
    public static class IndexServiceStatus {
        private long totalIndexed;
        private long totalFailed;
        private LuceneIndexManager.IndexStats indexStats;
        private boolean isRunning;
    }
}
