package com.logsearch.ingestion;

import com.logsearch.model.LogEntry;
import com.logsearch.model.LogLevel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 日志接入服务
 * 提供多种日志接入方式：HTTP API、文件监听、UDP/TCP接收
 * 负责将日志数据写入队列并触发索引构建
 */
@Slf4j
@Service
public class LogIngestionService {

    @Autowired
    private LogParser logParser;

    @Autowired
    private LogBatchQueue logBatchQueue;

    /**
     * 应用统计
     */
    private final ConcurrentHashMap<String, AtomicLong> applicationStats = new ConcurrentHashMap<>();

    /**
     * 级别统计
     */
    private final ConcurrentHashMap<LogLevel, AtomicLong> levelStats = new ConcurrentHashMap<>();

    /**
     * 是否启用日志解析
     */
    @Value("${log.ingestion.parse-enabled:true}")
    private boolean parseEnabled;

    /**
     * 默认应用名称
     */
    @Value("${log.ingestion.default-application:default}")
    private String defaultApplication;

    /**
     * 默认模块名称
     */
    @Value("${log.ingestion.default-module:default}")
    private String defaultModule;

    @PostConstruct
    public void init() {
        log.info("初始化日志接入服务，解析: {}, 默认应用: {}", parseEnabled, defaultApplication);
        
        for (LogLevel level : LogLevel.values()) {
            levelStats.put(level, new AtomicLong(0));
        }
    }

    /**
     * 接收单条原始日志
     * @param logLine 日志行
     * @param application 应用名称（可选）
     * @param module 模块名称（可选）
     * @param sourceHost 源主机（可选）
     * @return 如果成功返回true
     */
    public boolean ingest(String logLine, String application, String module, String sourceHost) {
        if (logLine == null || logLine.trim().isEmpty()) {
            return false;
        }

        LogEntry entry;
        if (parseEnabled) {
            entry = logParser.parse(logLine);
        } else {
            entry = LogEntry.builder()
                .id(UUID.randomUUID().toString())
                .timestamp(LocalDateTime.now())
                .level(LogLevel.INFO)
                .message(logLine)
                .indexedAt(LocalDateTime.now())
                .build();
        }

        if (entry == null) {
            log.warn("无法解析日志行: {}", logLine);
            return false;
        }

        if (application != null && !application.isEmpty()) {
            entry.setApplication(application);
        } else {
            entry.setApplication(defaultApplication);
        }

        if (module != null && !module.isEmpty()) {
            entry.setModule(module);
        } else {
            entry.setModule(defaultModule);
        }

        if (sourceHost != null && !sourceHost.isEmpty()) {
            entry.setSourceHost(sourceHost);
        }

        updateStats(entry);
        return logBatchQueue.offer(entry);
    }

    /**
     * 接收单条原始日志（简化版本）
     * @param logLine 日志行
     * @return 如果成功返回true
     */
    public boolean ingest(String logLine) {
        return ingest(logLine, null, null, null);
    }

    /**
     * 批量接收原始日志
     * @param logLines 日志行列表
     * @param application 应用名称
     * @param module 模块名称
     * @param sourceHost 源主机
     * @return 成功接收的数量
     */
    public int ingestBatch(List<String> logLines, String application, String module, String sourceHost) {
        if (logLines == null || logLines.isEmpty()) {
            return 0;
        }

        List<LogEntry> entries = new ArrayList<>(logLines.size());
        
        if (parseEnabled) {
            List<LogEntry> parsed = logParser.parseMultiLine(logLines);
            for (LogEntry entry : parsed) {
                if (application != null && !application.isEmpty()) {
                    entry.setApplication(application);
                } else {
                    entry.setApplication(defaultApplication);
                }
                if (module != null && !module.isEmpty()) {
                    entry.setModule(module);
                } else {
                    entry.setModule(defaultModule);
                }
                if (sourceHost != null && !sourceHost.isEmpty()) {
                    entry.setSourceHost(sourceHost);
                }
                updateStats(entry);
                entries.add(entry);
            }
        } else {
            for (String line : logLines) {
                if (line == null || line.trim().isEmpty()) {
                    continue;
                }
                LogEntry entry = LogEntry.builder()
                    .id(UUID.randomUUID().toString())
                    .timestamp(LocalDateTime.now())
                    .level(LogLevel.INFO)
                    .message(line)
                    .application(application != null ? application : defaultApplication)
                    .module(module != null ? module : defaultModule)
                    .sourceHost(sourceHost)
                    .indexedAt(LocalDateTime.now())
                    .build();
                updateStats(entry);
                entries.add(entry);
            }
        }

        return logBatchQueue.offerAll(entries);
    }

    /**
     * 接收结构化日志（已解析的LogEntry）
     * @param entry 日志条目
     * @return 如果成功返回true
     */
    public boolean ingestStructured(LogEntry entry) {
        if (entry == null) {
            return false;
        }

        if (entry.getId() == null) {
            entry.setId(UUID.randomUUID().toString());
        }
        if (entry.getTimestamp() == null) {
            entry.setTimestamp(LocalDateTime.now());
        }
        if (entry.getLevel() == null) {
            entry.setLevel(LogLevel.INFO);
        }
        if (entry.getApplication() == null) {
            entry.setApplication(defaultApplication);
        }
        if (entry.getIndexedAt() == null) {
            entry.setIndexedAt(LocalDateTime.now());
        }

        updateStats(entry);
        return logBatchQueue.offer(entry);
    }

    /**
     * 批量接收结构化日志
     * @param entries 日志条目列表
     * @return 成功接收的数量
     */
    public int ingestStructuredBatch(List<LogEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return 0;
        }

        List<LogEntry> processed = new ArrayList<>(entries.size());
        for (LogEntry entry : entries) {
            if (entry == null) {
                continue;
            }
            if (entry.getId() == null) {
                entry.setId(UUID.randomUUID().toString());
            }
            if (entry.getTimestamp() == null) {
                entry.setTimestamp(LocalDateTime.now());
            }
            if (entry.getLevel() == null) {
                entry.setLevel(LogLevel.INFO);
            }
            if (entry.getApplication() == null) {
                entry.setApplication(defaultApplication);
            }
            if (entry.getIndexedAt() == null) {
                entry.setIndexedAt(LocalDateTime.now());
            }
            updateStats(entry);
            processed.add(entry);
        }

        return logBatchQueue.offerAll(processed);
    }

    /**
     * 更新统计信息
     */
    private void updateStats(LogEntry entry) {
        if (entry.getApplication() != null) {
            applicationStats
                .computeIfAbsent(entry.getApplication(), k -> new AtomicLong(0))
                .incrementAndGet();
        }
        if (entry.getLevel() != null) {
            levelStats.get(entry.getLevel()).incrementAndGet();
        }
    }

    /**
     * 获取接入服务状态
     * @return 状态信息
     */
    public IngestionStatus getStatus() {
        return IngestionStatus.builder()
            .queueStatus(logBatchQueue.getStatus())
            .applicationStats(new ConcurrentHashMap<>(applicationStats))
            .levelStats(buildLevelStatsMap())
            .parseEnabled(parseEnabled)
            .defaultApplication(defaultApplication)
            .build();
    }

    /**
     * 构建级别统计Map
     */
    private Map<String, Long> buildLevelStatsMap() {
        Map<String, Long> stats = new java.util.HashMap<>();
        levelStats.forEach((level, count) -> stats.put(level.getName(), count.get()));
        return stats;
    }

    /**
     * 重置统计信息
     */
    public void resetStats() {
        applicationStats.clear();
        for (AtomicLong count : levelStats.values()) {
            count.set(0);
        }
        log.info("接入服务统计已重置");
    }

    /**
     * 接入服务状态类
     */
    @lombok.Builder
    @lombok.Data
    public static class IngestionStatus {
        private LogBatchQueue.QueueStatus queueStatus;
        private Map<String, AtomicLong> applicationStats;
        private Map<String, Long> levelStats;
        private boolean parseEnabled;
        private String defaultApplication;
    }
}
