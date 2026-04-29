package com.logsearch.model;

import lombok.Builder;
import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * 日志条目核心模型
 * 表示一条完整的日志记录，包含所有必要的元数据和内容
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LogEntry {

    /**
     * 日志唯一标识符，使用UUID生成
     */
    private String id;

    /**
     * 日志时间戳，记录日志产生的时间
     */
    private LocalDateTime timestamp;

    /**
     * 日志级别
     */
    private LogLevel level;

    /**
     * 应用名称，标识日志来源的应用
     */
    private String application;

    /**
     * 模块名称，标识日志来源的模块
     */
    private String module;

    /**
     * 线程名称，记录产生日志的线程
     */
    private String threadName;

    /**
     * 类名，记录产生日志的类
     */
    private String className;

    /**
     * 方法名，记录产生日志的方法
     */
    private String methodName;

    /**
     * 行号，记录日志所在的代码行
     */
    private Integer lineNumber;

    /**
     * 日志消息内容
     */
    private String message;

    /**
     * 异常栈信息（如果是异常日志）
     */
    private String exceptionStack;

    /**
     * 异常类型名称
     */
    private String exceptionType;

    /**
     * 异常消息
     */
    private String exceptionMessage;

    /**
     * 扩展属性，用于存储自定义键值对
     */
    @Builder.Default
    private Map<String, String> properties = new HashMap<>();

    /**
     * 日志来源主机IP
     */
    private String sourceHost;

    /**
     * 日志来源进程ID
     */
    private String processId;

    /**
     * 追踪ID，用于分布式追踪
     */
    private String traceId;

    /**
     * 跨度ID，用于分布式追踪
     */
    private String spanId;

    /**
     * 日志索引时间，记录日志被索引的时间
     */
    private LocalDateTime indexedAt;

    /**
     * 索引目录路径
     */
    private String indexPath;

    /**
     * 将日志条目转换为Map，方便构建Lucene文档
     * @return 包含所有字段的Map
     */
    public Map<String, Object> toMap() {
        Map<String, Object> map = new HashMap<>();
        map.put("id", id);
        map.put("timestamp", timestamp != null ? timestamp.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null);
        map.put("level", level != null ? level.getName() : null);
        map.put("application", application);
        map.put("module", module);
        map.put("threadName", threadName);
        map.put("className", className);
        map.put("methodName", methodName);
        map.put("lineNumber", lineNumber);
        map.put("message", message);
        map.put("exceptionStack", exceptionStack);
        map.put("exceptionType", exceptionType);
        map.put("exceptionMessage", exceptionMessage);
        map.put("sourceHost", sourceHost);
        map.put("processId", processId);
        map.put("traceId", traceId);
        map.put("spanId", spanId);
        map.put("indexedAt", indexedAt != null ? indexedAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null);
        
        if (properties != null && !properties.isEmpty()) {
            properties.forEach((key, value) -> map.put("prop_" + key, value));
        }
        
        return map;
    }

    /**
     * 判断是否为异常日志
     * @return 如果包含异常信息则返回true
     */
    public boolean isExceptionLog() {
        return exceptionType != null && !exceptionType.isEmpty();
    }

    /**
     * 获取日志的严重程度值
     * @return 严重程度值
     */
    public int getSeverity() {
        return level != null ? level.getSeverity() : LogLevel.INFO.getSeverity();
    }
}
