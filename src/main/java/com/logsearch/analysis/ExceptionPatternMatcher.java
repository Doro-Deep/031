package com.logsearch.analysis;

import com.logsearch.model.LogEntry;
import lombok.Builder;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 异常模式匹配器
 * 用于识别和匹配日志中的异常模式
 * 支持内置异常模式和自定义异常模式
 */
@Slf4j
@Component
public class ExceptionPatternMatcher {

    /**
     * 异常模式存储
     * key: 模式名称, value: 模式定义
     */
    private final ConcurrentHashMap<String, ExceptionPattern> patterns = new ConcurrentHashMap<>();

    /**
     * 异常统计
     * key: 模式名称, value: 匹配次数
     */
    private final ConcurrentHashMap<String, Long> matchCounts = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        log.info("初始化异常模式匹配器...");
        
        registerBuiltInPatterns();
        
        log.info("异常模式匹配器初始化完成，共注册 {} 个模式", patterns.size());
    }

    /**
     * 注册内置异常模式
     */
    private void registerBuiltInPatterns() {
        registerPattern(ExceptionPattern.builder()
            .name("NULL_POINTER_EXCEPTION")
            .displayName("空指针异常")
            .description("程序尝试访问空对象的属性或方法")
            .patternString("java\\.lang\\.NullPointerException")
            .severity(5)
            .category("Runtime")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("INDEX_OUT_OF_BOUNDS_EXCEPTION")
            .displayName("数组越界异常")
            .description("程序尝试访问数组或集合中不存在的索引")
            .patternString("java\\.lang\\.(Array)?IndexOutOfBoundsException")
            .severity(5)
            .category("Runtime")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("CLASS_NOT_FOUND_EXCEPTION")
            .displayName("类未找到异常")
            .description("程序尝试加载不存在的类")
            .patternString("java\\.lang\\.ClassNotFoundException")
            .severity(4)
            .category("ClassLoading")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("NO_CLASS_DEF_FOUND_ERROR")
            .displayName("类定义未找到错误")
            .description("类在编译时存在，但运行时找不到")
            .patternString("java\\.lang\\.NoClassDefFoundError")
            .severity(5)
            .category("ClassLoading")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("SQL_EXCEPTION")
            .displayName("SQL异常")
            .description("数据库操作异常")
            .patternString("java\\.sql\\.SQLException")
            .severity(4)
            .category("Database")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("IO_EXCEPTION")
            .displayName("IO异常")
            .description("文件或网络IO操作异常")
            .patternString("java\\.io\\.IOException")
            .severity(3)
            .category("IO")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("TIMEOUT_EXCEPTION")
            .displayName("超时异常")
            .description("操作超时")
            .patternString("(java\\.util\\.concurrent\\.TimeoutException|java\\.net\\.SocketTimeoutException)")
            .severity(3)
            .category("Timeout")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("CONNECT_EXCEPTION")
            .displayName("连接异常")
            .description("网络连接失败")
            .patternString("java\\.net\\.(ConnectException|NoRouteToHostException|UnknownHostException)")
            .severity(4)
            .category("Network")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("OUT_OF_MEMORY_ERROR")
            .displayName("内存溢出错误")
            .description("JVM内存不足")
            .patternString("java\\.lang\\.OutOfMemoryError")
            .severity(5)
            .category("JVM")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("STACK_OVERFLOW_ERROR")
            .displayName("栈溢出错误")
            .description("方法调用层次过深导致栈溢出")
            .patternString("java\\.lang\\.StackOverflowError")
            .severity(5)
            .category("JVM")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("ILLEGAL_ARGUMENT_EXCEPTION")
            .displayName("非法参数异常")
            .description("方法接收到非法参数")
            .patternString("java\\.lang\\.IllegalArgumentException")
            .severity(3)
            .category("Runtime")
            .build());

        registerPattern(ExceptionPattern.builder()
            .name("ILLEGAL_STATE_EXCEPTION")
            .displayName("非法状态异常")
            .description("对象状态不正确")
            .patternString("java\\.lang\\.IllegalStateException")
            .severity(3)
            .category("Runtime")
            .build());

        log.info("已注册 {} 个内置异常模式", patterns.size());
    }

    /**
     * 注册异常模式
     * @param pattern 异常模式
     */
    public void registerPattern(ExceptionPattern pattern) {
        if (pattern == null || pattern.getName() == null) {
            return;
        }
        
        try {
            Pattern compiledPattern = Pattern.compile(pattern.getPatternString(), Pattern.DOTALL);
            pattern.setCompiledPattern(compiledPattern);
            patterns.put(pattern.getName(), pattern);
            matchCounts.putIfAbsent(pattern.getName(), 0L);
            log.debug("注册异常模式: {}", pattern.getName());
        } catch (Exception e) {
            log.error("编译异常模式失败: {}", pattern.getName(), e);
        }
    }

    /**
     * 注销异常模式
     * @param patternName 模式名称
     */
    public void unregisterPattern(String patternName) {
        if (patternName == null) {
            return;
        }
        
        patterns.remove(patternName);
        matchCounts.remove(patternName);
        log.info("注销异常模式: {}", patternName);
    }

    /**
     * 匹配日志中的异常模式
     * @param logEntry 日志条目
     * @return 匹配结果列表
     */
    public List<ExceptionMatchResult> match(LogEntry logEntry) {
        List<ExceptionMatchResult> results = new ArrayList<>();
        
        if (logEntry == null) {
            return results;
        }

        String text = buildMatchText(logEntry);
        
        for (Map.Entry<String, ExceptionPattern> entry : patterns.entrySet()) {
            ExceptionPattern pattern = entry.getValue();
            Pattern compiledPattern = pattern.getCompiledPattern();
            
            if (compiledPattern == null) {
                continue;
            }

            Matcher matcher = compiledPattern.matcher(text);
            if (matcher.find()) {
                matchCounts.merge(entry.getKey(), 1L, Long::sum);
                
                ExceptionMatchResult result = ExceptionMatchResult.builder()
                    .patternName(pattern.getName())
                    .displayName(pattern.getDisplayName())
                    .description(pattern.getDescription())
                    .category(pattern.getCategory())
                    .severity(pattern.getSeverity())
                    .matchedText(matcher.group())
                    .logId(logEntry.getId())
                    .timestamp(logEntry.getTimestamp())
                    .build();
                
                results.add(result);
                
                log.debug("匹配到异常模式: {} in log {}", pattern.getName(), logEntry.getId());
            }
        }

        return results;
    }

    /**
     * 批量匹配日志
     * @param logEntries 日志列表
     * @return 所有匹配结果
     */
    public List<ExceptionMatchResult> matchAll(List<LogEntry> logEntries) {
        List<ExceptionMatchResult> allResults = new ArrayList<>();
        
        if (logEntries == null || logEntries.isEmpty()) {
            return allResults;
        }

        for (LogEntry entry : logEntries) {
            List<ExceptionMatchResult> matches = match(entry);
            allResults.addAll(matches);
        }

        return allResults;
    }

    /**
     * 构建用于匹配的文本
     */
    private String buildMatchText(LogEntry logEntry) {
        StringBuilder sb = new StringBuilder();
        
        if (logEntry.getMessage() != null) {
            sb.append(logEntry.getMessage());
        }
        
        if (logEntry.getExceptionStack() != null) {
            sb.append("\n").append(logEntry.getExceptionStack());
        }
        
        if (logEntry.getExceptionType() != null) {
            sb.append("\n").append(logEntry.getExceptionType());
        }
        
        if (logEntry.getExceptionMessage() != null) {
            sb.append("\n").append(logEntry.getExceptionMessage());
        }
        
        return sb.toString();
    }

    /**
     * 获取所有已注册的异常模式
     */
    public Map<String, ExceptionPattern> getAllPatterns() {
        return new HashMap<>(patterns);
    }

    /**
     * 获取匹配统计
     */
    public Map<String, Long> getMatchStats() {
        return new HashMap<>(matchCounts);
    }

    /**
     * 重置匹配统计
     */
    public void resetStats() {
        matchCounts.replaceAll((k, v) -> 0L);
        log.info("异常匹配统计已重置");
    }

    /**
     * 异常模式定义
     */
    @Data
    @Builder
    public static class ExceptionPattern {
        private String name;
        private String displayName;
        private String description;
        private String patternString;
        private Pattern compiledPattern;
        private int severity;
        private String category;
    }

    /**
     * 异常匹配结果
     */
    @Data
    @Builder
    public static class ExceptionMatchResult {
        private String patternName;
        private String displayName;
        private String description;
        private String category;
        private int severity;
        private String matchedText;
        private String logId;
        private java.time.LocalDateTime timestamp;
    }
}
