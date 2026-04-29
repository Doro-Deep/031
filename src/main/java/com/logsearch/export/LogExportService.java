package com.logsearch.export;

import com.logsearch.model.LogEntry;
import com.logsearch.model.LogLevel;
import com.logsearch.model.SearchRequest;
import com.logsearch.search.SearchService;
import com.opencsv.CSVWriter;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 日志导出服务
 * 支持将日志导出为多种格式：CSV、JSON、TXT
 * 支持批量导出、异步导出、导出进度追踪
 */
@Slf4j
@Service
public class LogExportService {

    @Autowired
    private SearchService searchService;

    /**
     * 导出文件存储目录
     */
    @Value("${log.export.directory:./data/exports}")
    private String exportDirectory;

    /**
     * 单次导出最大条数
     */
    @Value("${log.export.max-records:100000}")
    private int maxRecords;

    /**
     * 导出任务存储
     * key: 任务ID, value: 导出任务
     */
    private final ConcurrentHashMap<String, ExportTask> tasks = new ConcurrentHashMap<>();

    /**
     * 日期时间格式器
     */
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FILE_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    /**
     * 导出格式枚举
     */
    public enum ExportFormat {
        CSV,
        JSON,
        TXT
    }

    /**
     * 创建导出任务
     * @param request 搜索请求
     * @param format 导出格式
     * @return 任务ID
     */
    public String createExportTask(SearchRequest request, ExportFormat format) {
        String taskId = UUID.randomUUID().toString();
        
        ExportTask task = ExportTask.builder()
            .id(taskId)
            .status(ExportStatus.PENDING)
            .format(format)
            .request(request)
            .createdAt(LocalDateTime.now())
            .totalRecords(0L)
            .processedRecords(0L)
            .build();
        
        tasks.put(taskId, task);
        
        log.info("创建导出任务: {}, 格式: {}", taskId, format);
        
        new Thread(() -> executeExportTask(taskId)).start();
        
        return taskId;
    }

    /**
     * 获取导出任务状态
     * @param taskId 任务ID
     * @return 导出任务
     */
    public ExportTask getTaskStatus(String taskId) {
        return tasks.get(taskId);
    }

    /**
     * 获取所有导出任务
     */
    public List<ExportTask> getAllTasks() {
        return new ArrayList<>(tasks.values());
    }

    /**
     * 删除导出任务
     */
    public boolean deleteTask(String taskId) {
        ExportTask task = tasks.remove(taskId);
        if (task != null && task.getFilePath() != null) {
            try {
                Files.deleteIfExists(Paths.get(task.getFilePath()));
            } catch (IOException e) {
                log.error("删除导出文件失败: {}", task.getFilePath(), e);
            }
        }
        return task != null;
    }

    /**
     * 立即导出（同步方式）
     * @param logs 日志列表
     * @param format 导出格式
     * @return 导出结果
     */
    public ExportResult exportSync(List<LogEntry> logs, ExportFormat format) {
        if (logs == null || logs.isEmpty()) {
            return ExportResult.builder()
                .success(false)
                .message("没有数据可导出")
                .build();
        }

        try {
            Path exportPath = ensureExportDirectory();
            String fileName = "export_" + FILE_DATE_FORMATTER.format(LocalDateTime.now()) + 
                "." + format.name().toLowerCase();
            Path filePath = exportPath.resolve(fileName);

            switch (format) {
                case CSV:
                    exportToCsv(logs, filePath);
                    break;
                case JSON:
                    exportToJson(logs, filePath);
                    break;
                case TXT:
                    exportToTxt(logs, filePath);
                    break;
            }

            log.info("导出完成，共 {} 条记录，文件: {}", logs.size(), filePath);
            
            return ExportResult.builder()
                .success(true)
                .message("导出成功")
                .recordCount((long) logs.size())
                .filePath(filePath.toString())
                .fileName(fileName)
                .build();

        } catch (Exception e) {
            log.error("导出失败", e);
            return ExportResult.builder()
                .success(false)
                .message("导出失败: " + e.getMessage())
                .build();
        }
    }

    /**
     * 执行导出任务
     */
    private void executeExportTask(String taskId) {
        ExportTask task = tasks.get(taskId);
        if (task == null) {
            return;
        }

        try {
            task.setStatus(ExportStatus.RUNNING);
            task.setStartedAt(LocalDateTime.now());

            SearchRequest request = task.getRequest();
            if (request == null) {
                request = SearchRequest.builder()
                    .pageSize(maxRecords)
                    .build();
            } else {
                request.setPage(0);
                request.setPageSize(Math.min(request.getPageSize(), maxRecords));
            }

            var result = searchService.search(request);
            
            if (result.getLogs() == null || result.getLogs().isEmpty()) {
                task.setStatus(ExportStatus.COMPLETED);
                task.setCompletedAt(LocalDateTime.now());
                task.setMessage("没有数据可导出");
                task.setTotalRecords(0L);
                task.setProcessedRecords(0L);
                return;
            }

            task.setTotalRecords((long) result.getLogs().size());

            Path exportPath = ensureExportDirectory();
            String fileName = "export_" + taskId.substring(0, 8) + "_" + 
                FILE_DATE_FORMATTER.format(LocalDateTime.now()) + 
                "." + task.getFormat().name().toLowerCase();
            Path filePath = exportPath.resolve(fileName);

            switch (task.getFormat()) {
                case CSV:
                    exportToCsv(result.getLogs(), filePath);
                    break;
                case JSON:
                    exportToJson(result.getLogs(), filePath);
                    break;
                case TXT:
                    exportToTxt(result.getLogs(), filePath);
                    break;
            }

            task.setStatus(ExportStatus.COMPLETED);
            task.setCompletedAt(LocalDateTime.now());
            task.setProcessedRecords((long) result.getLogs().size());
            task.setFilePath(filePath.toString());
            task.setFileName(fileName);
            task.setMessage("导出成功");

            log.info("导出任务完成: {}, 共 {} 条记录", taskId, result.getLogs().size());

        } catch (Exception e) {
            log.error("导出任务失败: {}", taskId, e);
            task.setStatus(ExportStatus.FAILED);
            task.setCompletedAt(LocalDateTime.now());
            task.setMessage("导出失败: " + e.getMessage());
        }
    }

    /**
     * 导出到CSV
     */
    private void exportToCsv(List<LogEntry> logs, Path filePath) throws IOException {
        try (CSVWriter writer = new CSVWriter(new OutputStreamWriter(
                Files.newOutputStream(filePath), StandardCharsets.UTF_8))) {
            
            String[] header = {
                "ID", "时间戳", "级别", "应用", "模块", "线程",
                "类名", "方法名", "行号", "消息", "异常类型", "异常消息",
                "源主机", "进程ID", "TraceID", "SpanID"
            };
            writer.writeNext(header);

            for (LogEntry log : logs) {
                String[] row = {
                    safeString(log.getId()),
                    log.getTimestamp() != null ? log.getTimestamp().format(DATE_FORMATTER) : "",
                    log.getLevel() != null ? log.getLevel().getName() : "",
                    safeString(log.getApplication()),
                    safeString(log.getModule()),
                    safeString(log.getThreadName()),
                    safeString(log.getClassName()),
                    safeString(log.getMethodName()),
                    log.getLineNumber() != null ? log.getLineNumber().toString() : "",
                    safeString(log.getMessage()),
                    safeString(log.getExceptionType()),
                    safeString(log.getExceptionMessage()),
                    safeString(log.getSourceHost()),
                    safeString(log.getProcessId()),
                    safeString(log.getTraceId()),
                    safeString(log.getSpanId())
                };
                writer.writeNext(row);
            }
        }
    }

    /**
     * 导出到JSON
     */
    private void exportToJson(List<LogEntry> logs, Path filePath) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8)) {
            writer.write("[\n");
            
            for (int i = 0; i < logs.size(); i++) {
                LogEntry logEntry = logs.get(i);
                String json = logEntryToJson(logEntry);
                
                if (i > 0) {
                    writer.write(",\n");
                }
                writer.write("  " + json);
            }
            
            writer.write("\n]");
        }
    }

    /**
     * 导出到TXT
     */
    private void exportToTxt(List<LogEntry> logs, Path filePath) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8)) {
            for (LogEntry logEntry : logs) {
                String line = formatLogEntry(logEntry);
                writer.write(line);
                writer.newLine();
                
                if (logEntry.getExceptionStack() != null && !logEntry.getExceptionStack().isEmpty()) {
                    writer.write(logEntry.getExceptionStack());
                    writer.newLine();
                }
            }
        }
    }

    /**
     * 格式化日志条目为文本
     */
    private String formatLogEntry(LogEntry entry) {
        StringBuilder sb = new StringBuilder();
        
        if (entry.getTimestamp() != null) {
            sb.append("[").append(entry.getTimestamp().format(DATE_FORMATTER)).append("] ");
        }
        
        if (entry.getLevel() != null) {
            sb.append("[").append(entry.getLevel().getName()).append("] ");
        }
        
        if (entry.getApplication() != null) {
            sb.append("[").append(entry.getApplication()).append("] ");
        }
        
        if (entry.getThreadName() != null) {
            sb.append("[").append(entry.getThreadName()).append("] ");
        }
        
        if (entry.getClassName() != null) {
            sb.append(entry.getClassName());
            if (entry.getMethodName() != null) {
                sb.append(".").append(entry.getMethodName());
            }
            if (entry.getLineNumber() != null) {
                sb.append(":").append(entry.getLineNumber());
            }
            sb.append(" - ");
        }
        
        if (entry.getMessage() != null) {
            sb.append(entry.getMessage());
        }
        
        return sb.toString();
    }

    /**
     * 将日志条目转换为JSON
     */
    private String logEntryToJson(LogEntry entry) {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        
        appendJsonField(sb, "id", entry.getId(), true);
        appendJsonField(sb, "timestamp", entry.getTimestamp() != null ? 
            entry.getTimestamp().format(DATE_FORMATTER) : null, true);
        appendJsonField(sb, "level", entry.getLevel() != null ? entry.getLevel().getName() : null, true);
        appendJsonField(sb, "application", entry.getApplication(), true);
        appendJsonField(sb, "module", entry.getModule(), true);
        appendJsonField(sb, "threadName", entry.getThreadName(), true);
        appendJsonField(sb, "className", entry.getClassName(), true);
        appendJsonField(sb, "methodName", entry.getMethodName(), true);
        
        if (entry.getLineNumber() != null) {
            sb.append("\"lineNumber\":").append(entry.getLineNumber()).append(",");
        }
        
        appendJsonField(sb, "message", entry.getMessage(), true);
        appendJsonField(sb, "exceptionType", entry.getExceptionType(), true);
        appendJsonField(sb, "exceptionMessage", entry.getExceptionMessage(), true);
        appendJsonField(sb, "sourceHost", entry.getSourceHost(), true);
        appendJsonField(sb, "processId", entry.getProcessId(), true);
        appendJsonField(sb, "traceId", entry.getTraceId(), true);
        appendJsonField(sb, "spanId", entry.getSpanId(), false);
        
        sb.append("}");
        return sb.toString();
    }

    private void appendJsonField(StringBuilder sb, String name, String value, boolean addComma) {
        if (value != null) {
            sb.append("\"").append(name).append("\":\"")
              .append(escapeJson(value)).append("\"");
            if (addComma) {
                sb.append(",");
            }
        }
    }

    private String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\n", "\\n")
                    .replace("\r", "\\r")
                    .replace("\t", "\\t");
    }

    private String safeString(String value) {
        return value != null ? value : "";
    }

    /**
     * 确保导出目录存在
     */
    private Path ensureExportDirectory() throws IOException {
        Path path = Paths.get(exportDirectory);
        if (!Files.exists(path)) {
            Files.createDirectories(path);
        }
        return path;
    }

    /**
     * 导出任务状态
     */
    public enum ExportStatus {
        PENDING,
        RUNNING,
        COMPLETED,
        FAILED
    }

    /**
     * 导出任务
     */
    @Data
    @Builder
    public static class ExportTask {
        private String id;
        private ExportStatus status;
        private ExportFormat format;
        private SearchRequest request;
        private LocalDateTime createdAt;
        private LocalDateTime startedAt;
        private LocalDateTime completedAt;
        private Long totalRecords;
        private Long processedRecords;
        private String filePath;
        private String fileName;
        private String message;
    }

    /**
     * 导出结果
     */
    @Data
    @Builder
    public static class ExportResult {
        private boolean success;
        private String message;
        private Long recordCount;
        private String filePath;
        private String fileName;
    }
}
