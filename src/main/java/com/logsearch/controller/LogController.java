package com.logsearch.controller;

import com.logsearch.analysis.ExceptionPatternMatcher;
import com.logsearch.ingestion.LogIngestionService;
import com.logsearch.model.*;
import com.logsearch.search.SearchService;
import com.logsearch.security.RequirePermission;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 日志控制器
 * 提供日志接入、搜索、统计等接口
 */
@Slf4j
@RestController
@RequestMapping("/api/logs")
public class LogController {

    @Autowired
    private LogIngestionService ingestionService;

    @Autowired
    private SearchService searchService;

    @Autowired
    private ExceptionPatternMatcher exceptionMatcher;

    /**
     * 接收单条日志
     */
    @PostMapping("/ingest")
    @RequirePermission(Permission.VIEW_LOGS)
    public ApiResponse<String> ingestLog(
            @RequestBody IngestRequest request,
            @RequestParam(required = false) String application,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String sourceHost) {
        
        if (request == null || request.getMessage() == null) {
            return ApiResponse.badRequest("日志消息不能为空");
        }

        boolean success;
        if (request.isStructured()) {
            LogEntry entry = LogEntry.builder()
                .timestamp(request.getTimestamp())
                .level(request.getLevel() != null ? LogLevel.fromString(request.getLevel()) : null)
                .application(application != null ? application : request.getApplication())
                .module(module != null ? module : request.getModule())
                .threadName(request.getThreadName())
                .className(request.getClassName())
                .methodName(request.getMethodName())
                .lineNumber(request.getLineNumber())
                .message(request.getMessage())
                .exceptionType(request.getExceptionType())
                .exceptionMessage(request.getExceptionMessage())
                .exceptionStack(request.getExceptionStack())
                .sourceHost(sourceHost != null ? sourceHost : request.getSourceHost())
                .traceId(request.getTraceId())
                .spanId(request.getSpanId())
                .build();
            
            success = ingestionService.ingestStructured(entry);
        } else {
            success = ingestionService.ingest(request.getMessage(), application, module, sourceHost);
        }

        if (success) {
            return ApiResponse.success("日志接收成功");
        } else {
            return ApiResponse.error("日志接收失败，队列可能已满");
        }
    }

    /**
     * 批量接收日志
     */
    @PostMapping("/ingest/batch")
    @RequirePermission(Permission.VIEW_LOGS)
    public ApiResponse<Integer> ingestBatch(
            @RequestBody BatchIngestRequest request,
            @RequestParam(required = false) String application,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String sourceHost) {
        
        if (request == null || request.getLogs() == null || request.getLogs().isEmpty()) {
            return ApiResponse.badRequest("日志列表不能为空");
        }

        int count;
        if (Boolean.TRUE.equals(request.getStructured())) {
            List<LogEntry> entries = request.getLogs();
            count = ingestionService.ingestStructuredBatch(entries);
        } else {
            List<String> lines = new java.util.ArrayList<>();
            for (Object item : request.getLogs()) {
                if (item instanceof String) {
                    lines.add((String) item);
                }
            }
            count = ingestionService.ingestBatch(lines, application, module, sourceHost);
        }

        return ApiResponse.success(count, "批量接收完成，共 " + count + " 条");
    }

    /**
     * 搜索日志
     */
    @PostMapping("/search")
    @RequirePermission(Permission.SEARCH_LOGS)
    public ApiResponse<SearchResult> search(@RequestBody SearchRequest request) {
        if (request == null) {
            request = SearchRequest.builder().build();
        }

        SearchResult result = searchService.search(request);
        
        if (result.getSuccess() != null && result.getSuccess()) {
            return ApiResponse.success(result);
        } else {
            return ApiResponse.error(result.getErrorMessage() != null ? result.getErrorMessage() : "搜索失败");
        }
    }

    /**
     * 根据ID获取日志详情
     */
    @GetMapping("/{id}")
    @RequirePermission(Permission.VIEW_LOGS)
    public ApiResponse<LogEntry> getById(@PathVariable String id) {
        if (id == null || id.trim().isEmpty()) {
            return ApiResponse.badRequest("日志ID不能为空");
        }

        LogEntry entry = searchService.findById(id);
        
        if (entry != null) {
            return ApiResponse.success(entry);
        } else {
            return ApiResponse.notFound("日志不存在");
        }
    }

    /**
     * 根据TraceID获取相关日志
     */
    @GetMapping("/trace/{traceId}")
    @RequirePermission(Permission.SEARCH_LOGS)
    public ApiResponse<List<LogEntry>> getByTraceId(
            @PathVariable String traceId,
            @RequestParam(defaultValue = "100") int limit) {
        
        if (traceId == null || traceId.trim().isEmpty()) {
            return ApiResponse.badRequest("TraceID不能为空");
        }

        List<LogEntry> entries = searchService.findByTraceId(traceId, limit);
        return ApiResponse.success(entries);
    }

    /**
     * 获取统计信息
     */
    @GetMapping("/statistics")
    @RequirePermission(Permission.VIEW_STATISTICS)
    public ApiResponse<Map<String, Object>> getStatistics(
            @RequestParam(required = false) String startTime,
            @RequestParam(required = false) String endTime) {
        
        LocalDateTime start = parseDateTime(startTime);
        LocalDateTime end = parseDateTime(endTime);
        
        Map<String, Object> stats = searchService.getStatistics(start, end);
        return ApiResponse.success(stats);
    }

    /**
     * 匹配异常模式
     */
    @PostMapping("/match-exceptions")
    @RequirePermission(Permission.VIEW_EXCEPTIONS)
    public ApiResponse<List<ExceptionPatternMatcher.ExceptionMatchResult>> matchExceptions(
            @RequestBody List<LogEntry> logs) {
        
        if (logs == null || logs.isEmpty()) {
            return ApiResponse.success(new java.util.ArrayList<>());
        }

        List<ExceptionPatternMatcher.ExceptionMatchResult> results = exceptionMatcher.matchAll(logs);
        return ApiResponse.success(results);
    }

    /**
     * 获取所有异常模式
     */
    @GetMapping("/exception-patterns")
    @RequirePermission(Permission.VIEW_EXCEPTIONS)
    public ApiResponse<Map<String, ExceptionPatternMatcher.ExceptionPattern>> getExceptionPatterns() {
        Map<String, ExceptionPatternMatcher.ExceptionPattern> patterns = exceptionMatcher.getAllPatterns();
        return ApiResponse.success(patterns);
    }

    /**
     * 获取接入服务状态
     */
    @GetMapping("/ingestion-status")
    @RequirePermission(Permission.VIEW_STATISTICS)
    public ApiResponse<LogIngestionService.IngestionStatus> getIngestionStatus() {
        LogIngestionService.IngestionStatus status = ingestionService.getStatus();
        return ApiResponse.success(status);
    }

    /**
     * 解析日期时间
     */
    private LocalDateTime parseDateTime(String str) {
        if (str == null || str.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(str);
        } catch (Exception e) {
            try {
                return LocalDateTime.parse(str, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            } catch (Exception ex) {
                return null;
            }
        }
    }

    /**
     * 日志接收请求
     */
    @Data
    public static class IngestRequest {
        private boolean structured;
        private LocalDateTime timestamp;
        private String level;
        private String application;
        private String module;
        private String threadName;
        private String className;
        private String methodName;
        private Integer lineNumber;
        private String message;
        private String exceptionType;
        private String exceptionMessage;
        private String exceptionStack;
        private String sourceHost;
        private String traceId;
        private String spanId;
    }

    /**
     * 批量接收请求
     */
    @Data
    public static class BatchIngestRequest {
        private List logs;
        private Boolean structured;
    }
}
