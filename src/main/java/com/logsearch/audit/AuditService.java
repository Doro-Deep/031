package com.logsearch.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.logsearch.model.User;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 审计日志服务
 * 记录系统关键操作，支持内存缓冲和文件持久化
 */
@Slf4j
@Service
public class AuditService {

    /**
     * 审计日志存储目录
     */
    @Value("${log.audit.directory:./data/audit}")
    private String auditDirectory;

    /**
     * 内存缓冲区大小
     */
    @Value("${log.audit.buffer-size:1000}")
    private int bufferSize;

    /**
     * 自动刷新间隔（秒）
     */
    @Value("${log.audit.flush-interval-sec:60}")
    private int flushIntervalSec;

    /**
     * 内存缓冲区
     */
    private final ConcurrentLinkedQueue<AuditLog> auditBuffer = new ConcurrentLinkedQueue<>();

    /**
     * 定时调度器
     */
    private ScheduledExecutorService scheduler;

    /**
     * JSON序列化器
     */
    private final ObjectMapper objectMapper;

    /**
     * 日期格式器
     */
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    public AuditService() {
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    @PostConstruct
    public void init() {
        log.info("初始化审计日志服务，目录: {}, 缓冲区: {}, 刷新间隔: {}秒",
                auditDirectory, bufferSize, flushIntervalSec);

        try {
            Path path = Paths.get(auditDirectory);
            if (!Files.exists(path)) {
                Files.createDirectories(path);
            }
        } catch (IOException e) {
            log.error("创建审计目录失败", e);
        }

        scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleWithFixedDelay(
            this::flushBuffer,
            flushIntervalSec,
            flushIntervalSec,
            TimeUnit.SECONDS
        );

        log.info("审计日志服务初始化完成");
    }

    /**
     * 记录审计日志（同步）
     */
    public void log(AuditLog auditLog) {
        if (auditLog == null) {
            return;
        }

        auditBuffer.offer(auditLog);

        log.info("[AUDIT] 用户: {}, 操作: {}, 模块: {}, 描述: {}",
            auditLog.getUsername(),
            auditLog.getAction() != null ? auditLog.getAction().getName() : "UNKNOWN",
            auditLog.getModule() != null ? auditLog.getModule().getName() : "UNKNOWN",
            auditLog.getDescription()
        );

        if (auditBuffer.size() >= bufferSize) {
            flushBuffer();
        }
    }

    /**
     * 记录审计日志（异步）
     */
    @Async
    public void logAsync(AuditLog auditLog) {
        log(auditLog);
    }

    /**
     * 便捷方法：记录操作
     */
    public void record(
            User user,
            AuditAction action,
            AuditModule module,
            String description,
            Object details,
            Boolean success,
            String errorMessage,
            String clientIp,
            String requestUri,
            String requestMethod,
            Long durationMs) {

        String detailsJson = null;
        if (details != null) {
            try {
                detailsJson = objectMapper.writeValueAsString(details);
            } catch (JsonProcessingException e) {
                detailsJson = details.toString();
            }
        }

        AuditLog auditLog = AuditLog.builder()
            .id(UUID.randomUUID().toString())
            .timestamp(LocalDateTime.now())
            .action(action)
            .module(module)
            .username(user != null ? user.getUsername() : "SYSTEM")
            .userId(user != null ? user.getId() : null)
            .userRole(user != null && user.getRole() != null ? user.getRole().getName() : null)
            .description(description)
            .details(detailsJson)
            .clientIp(clientIp)
            .requestUri(requestUri)
            .requestMethod(requestMethod)
            .success(success)
            .errorMessage(errorMessage)
            .durationMs(durationMs)
            .build();

        log(auditLog);
    }

    /**
     * 便捷方法：记录成功操作
     */
    public void recordSuccess(
            User user,
            AuditAction action,
            AuditModule module,
            String description,
            String clientIp,
            String requestUri) {
        
        record(user, action, module, description, null, true, null, clientIp, requestUri, null, null);
    }

    /**
     * 便捷方法：记录失败操作
     */
    public void recordFailure(
            User user,
            AuditAction action,
            AuditModule module,
            String description,
            String errorMessage,
            String clientIp,
            String requestUri) {
        
        record(user, action, module, description, null, false, errorMessage, clientIp, requestUri, null, 0L);
    }

    /**
     * 刷新缓冲区到文件
     */
    public synchronized void flushBuffer() {
        if (auditBuffer.isEmpty()) {
            return;
        }

        List<AuditLog> logsToWrite = new ArrayList<>();
        AuditLog logEntry;
        while ((logEntry = auditBuffer.poll()) != null) {
            logsToWrite.add(logEntry);
        }

        if (logsToWrite.isEmpty()) {
            return;
        }

        try {
            String today = LocalDateTime.now().format(DATE_FORMATTER);
            Path filePath = Paths.get(auditDirectory, "audit-" + today + ".log");

            try (BufferedWriter writer = Files.newBufferedWriter(
                    filePath,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND)) {

                for (AuditLog entry : logsToWrite) {
                    String logLine = formatLogLine(entry);
                    writer.write(logLine);
                    writer.newLine();
                }
            }

            log.debug("审计日志已刷新到文件: {}，共 {} 条", filePath, logsToWrite.size());

        } catch (IOException e) {
            log.error("写入审计日志失败", e);
            
            for (AuditLog entry : logsToWrite) {
                auditBuffer.offer(entry);
            }
        }
    }

    /**
     * 格式化日志行
     */
    private String formatLogLine(AuditLog entry) {
        StringBuilder sb = new StringBuilder();
        
        sb.append("[").append(entry.getTimestamp() != null ? 
            entry.getTimestamp().format(TIME_FORMATTER) : "").append("] ");
        
        sb.append("[");
        if (entry.getAction() != null) {
            sb.append(entry.getAction().getName());
        }
        sb.append("] ");
        
        sb.append("[");
        if (entry.getModule() != null) {
            sb.append(entry.getModule().getName());
        }
        sb.append("] ");
        
        sb.append("[user:").append(entry.getUsername() != null ? entry.getUsername() : "UNKNOWN").append("] ");
        
        sb.append("[role:").append(entry.getUserRole() != null ? entry.getUserRole() : "UNKNOWN").append("] ");
        
        sb.append("[success:").append(Boolean.TRUE.equals(entry.getSuccess()) ? "YES" : "NO").append("] ");
        
        if (entry.getClientIp() != null) {
            sb.append("[ip:").append(entry.getClientIp()).append("] ");
        }
        
        if (entry.getDescription() != null) {
            sb.append(entry.getDescription());
        }
        
        if (entry.getDurationMs() != null && entry.getDurationMs() > 0) {
            sb.append(" (").append(entry.getDurationMs()).append("ms)");
        }
        
        if (entry.getErrorMessage() != null) {
            sb.append(" [错误: ").append(entry.getErrorMessage()).append("]");
        }
        
        if (entry.getDetails() != null) {
            sb.append(" [详情: ").append(entry.getDetails()).append("]");
        }
        
        return sb.toString();
    }

    /**
     * 查询审计日志（内存中的最近日志）
     */
    public List<AuditLog> getRecentLogs(int limit) {
        List<AuditLog> result = new ArrayList<>();
        int count = 0;
        
        for (AuditLog entry : auditBuffer) {
            if (count >= limit) {
                break;
            }
            result.add(entry);
            count++;
        }
        
        return result;
    }

    /**
     * 获取缓冲区大小
     */
    public int getBufferSize() {
        return auditBuffer.size();
    }

    /**
     * 关闭服务
     */
    public void shutdown() {
        log.info("关闭审计日志服务...");
        
        if (scheduler != null) {
            scheduler.shutdown();
            try {
                if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                    scheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                scheduler.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
        
        flushBuffer();
        
        log.info("审计日志服务已关闭");
    }
}
