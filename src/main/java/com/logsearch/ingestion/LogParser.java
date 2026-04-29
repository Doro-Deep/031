package com.logsearch.ingestion;

import com.logsearch.model.LogEntry;
import com.logsearch.model.LogLevel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 日志解析器
 * 支持多种日志格式的解析，包括标准格式、JSON格式、以及自定义正则表达式
 */
@Slf4j
@Component
public class LogParser {

    /**
     * 标准日志格式正则表达式
     * 格式示例: [2023-10-01 10:30:45.123] [INFO] [main] [com.example.MyClass] - 日志消息
     */
    private static final Pattern STANDARD_PATTERN = Pattern.compile(
        "^\\[(\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}[.,]?\\d*)\\]\\s*" +  // 时间戳
        "\\[(\\w+)\\]\\s*" +  // 日志级别
        "\\[([^\\]]+)\\]\\s*" +  // 线程名
        "(?:\\[([^\\]]+)\\]\\s*)?" +  // 类名（可选）
        "(?:\\((\\d+)\\)\\s*)?" +  // 行号（可选）
        "(?:-\\s*)?(.*)$",  // 消息
        Pattern.DOTALL
    );

    /**
     * Log4j默认格式正则
     */
    private static final Pattern LOG4J_PATTERN = Pattern.compile(
        "^(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}[.,]?\\d*)\\s+" +  // 时间戳
        "(\\w+)\\s+" +  // 日志级别
        "\\[(.*?)\\]\\s+" +  // 线程名
        "([\\w.$]+)\\s*" +  // 类名
        "(?::(\\d+))?\\s+" +  // 行号
        "-\\s+(.*)$",  // 消息
        Pattern.DOTALL
    );

    /**
     * 简单格式正则（只有时间戳、级别和消息）
     */
    private static final Pattern SIMPLE_PATTERN = Pattern.compile(
        "^(\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}[.,]?\\d*)\\s+" +  // 时间戳
        "(\\w+)\\s+" +  // 日志级别
        "(.*)$",  // 消息
        Pattern.DOTALL
    );

    /**
     * 日期时间格式器列表
     */
    private static final List<DateTimeFormatter> DATE_FORMATTERS = new ArrayList<>();

    static {
        DATE_FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
        DATE_FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss,SSS"));
        DATE_FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        DATE_FORMATTERS.add(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        DATE_FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"));
    }

    /**
     * 异常栈跟踪的起始模式
     */
    private static final Pattern EXCEPTION_START_PATTERN = Pattern.compile(
        "((?:java\\.|javax\\.|org\\.|com\\.|net\\.)[\\w.$]+Exception):\\s*(.*)$"
    );

    /**
     * 解析单行日志
     * @param logLine 日志行
     * @return 解析后的LogEntry，如果无法解析返回null
     */
    public LogEntry parse(String logLine) {
        if (logLine == null || logLine.trim().isEmpty()) {
            return null;
        }

        LogEntry entry = null;

        entry = tryParseStandardFormat(logLine);
        if (entry != null) {
            return entry;
        }

        entry = tryParseLog4jFormat(logLine);
        if (entry != null) {
            return entry;
        }

        entry = tryParseSimpleFormat(logLine);
        if (entry != null) {
            return entry;
        }

        return parseAsRawLog(logLine);
    }

    /**
     * 解析多行日志（用于解析异常栈等多行日志）
     * @param logLines 日志行列表
     * @return 解析后的LogEntry列表
     */
    public List<LogEntry> parseMultiLine(List<String> logLines) {
        List<LogEntry> entries = new ArrayList<>();
        if (logLines == null || logLines.isEmpty()) {
            return entries;
        }

        StringBuilder currentLog = new StringBuilder();
        LogEntry currentEntry = null;
        StringBuilder exceptionStack = new StringBuilder();
        boolean inException = false;

        for (String line : logLines) {
            LogEntry parsed = parse(line);
            
            if (parsed != null && isNewLogEntry(parsed, line)) {
                if (currentEntry != null) {
                    if (inException && exceptionStack.length() > 0) {
                        currentEntry.setExceptionStack(exceptionStack.toString().trim());
                    }
                    entries.add(currentEntry);
                }
                
                currentEntry = parsed;
                currentLog.setLength(0);
                currentLog.append(line);
                exceptionStack.setLength(0);
                inException = false;

                if (isExceptionLine(line)) {
                    inException = true;
                    Matcher matcher = EXCEPTION_START_PATTERN.matcher(line);
                    if (matcher.find()) {
                        currentEntry.setExceptionType(matcher.group(1));
                        currentEntry.setExceptionMessage(matcher.group(2));
                    }
                    exceptionStack.append(line).append("\n");
                }
            } else if (currentEntry != null) {
                if (inException || isExceptionContinuation(line)) {
                    inException = true;
                    exceptionStack.append(line).append("\n");
                    currentEntry.setMessage(currentEntry.getMessage() + "\n" + line);
                } else {
                    currentEntry.setMessage(currentEntry.getMessage() + "\n" + line);
                }
                currentLog.append("\n").append(line);
            }
        }

        if (currentEntry != null) {
            if (inException && exceptionStack.length() > 0) {
                currentEntry.setExceptionStack(exceptionStack.toString().trim());
            }
            entries.add(currentEntry);
        }

        return entries;
    }

    /**
     * 尝试解析标准格式
     */
    private LogEntry tryParseStandardFormat(String logLine) {
        Matcher matcher = STANDARD_PATTERN.matcher(logLine);
        if (matcher.matches()) {
            return LogEntry.builder()
                .id(UUID.randomUUID().toString())
                .timestamp(parseTimestamp(matcher.group(1)))
                .level(LogLevel.fromString(matcher.group(2)))
                .threadName(matcher.group(3))
                .className(matcher.group(4))
                .lineNumber(parseLineNumber(matcher.group(5)))
                .message(matcher.group(6))
                .indexedAt(LocalDateTime.now())
                .build();
        }
        return null;
    }

    /**
     * 尝试解析Log4j格式
     */
    private LogEntry tryParseLog4jFormat(String logLine) {
        Matcher matcher = LOG4J_PATTERN.matcher(logLine);
        if (matcher.matches()) {
            return LogEntry.builder()
                .id(UUID.randomUUID().toString())
                .timestamp(parseTimestamp(matcher.group(1)))
                .level(LogLevel.fromString(matcher.group(2)))
                .threadName(matcher.group(3))
                .className(matcher.group(4))
                .lineNumber(parseLineNumber(matcher.group(5)))
                .message(matcher.group(6))
                .indexedAt(LocalDateTime.now())
                .build();
        }
        return null;
    }

    /**
     * 尝试解析简单格式
     */
    private LogEntry tryParseSimpleFormat(String logLine) {
        Matcher matcher = SIMPLE_PATTERN.matcher(logLine);
        if (matcher.matches()) {
            return LogEntry.builder()
                .id(UUID.randomUUID().toString())
                .timestamp(parseTimestamp(matcher.group(1)))
                .level(LogLevel.fromString(matcher.group(2)))
                .message(matcher.group(3))
                .indexedAt(LocalDateTime.now())
                .build();
        }
        return null;
    }

    /**
     * 解析为原始日志（未知格式）
     */
    private LogEntry parseAsRawLog(String logLine) {
        return LogEntry.builder()
            .id(UUID.randomUUID().toString())
            .timestamp(LocalDateTime.now())
            .level(LogLevel.INFO)
            .message(logLine)
            .indexedAt(LocalDateTime.now())
            .build();
    }

    /**
     * 解析时间戳
     */
    private LocalDateTime parseTimestamp(String timestampStr) {
        if (timestampStr == null) {
            return LocalDateTime.now();
        }
        
        String trimmed = timestampStr.trim();
        for (DateTimeFormatter formatter : DATE_FORMATTERS) {
            try {
                return LocalDateTime.parse(trimmed, formatter);
            } catch (DateTimeParseException e) {
            }
        }
        
        log.debug("无法解析时间戳: {}, 使用当前时间", timestampStr);
        return LocalDateTime.now();
    }

    /**
     * 解析行号
     */
    private Integer parseLineNumber(String lineNumberStr) {
        if (lineNumberStr == null || lineNumberStr.trim().isEmpty()) {
            return null;
        }
        try {
            return Integer.parseInt(lineNumberStr.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 检查是否是新的日志条目
     */
    private boolean isNewLogEntry(LogEntry entry, String line) {
        return entry.getTimestamp() != null || entry.getLevel() != LogLevel.INFO;
    }

    /**
     * 检查是否是异常行
     */
    private boolean isExceptionLine(String line) {
        return EXCEPTION_START_PATTERN.matcher(line).find();
    }

    /**
     * 检查是否是异常续行
     */
    private boolean isExceptionContinuation(String line) {
        String trimmed = line.trim();
        return trimmed.startsWith("Caused by:") || 
               trimmed.startsWith("...") ||
               trimmed.startsWith("at ");
    }
}
