package com.logsearch.model;

import lombok.Getter;

/**
 * 日志级别枚举
 * 定义标准的日志级别，用于分类和检索
 */
@Getter
public enum LogLevel {
    
    /**
     * 详细调试信息，最细粒度的日志级别
     */
    TRACE("TRACE", 0),
    
    /**
     * 调试信息，用于开发调试
     */
    DEBUG("DEBUG", 1),
    
    /**
     * 一般信息，记录程序正常运行
     */
    INFO("INFO", 2),
    
    /**
     * 警告信息，可能有潜在问题
     */
    WARN("WARN", 3),
    
    /**
     * 错误信息，出现错误但不影响系统运行
     */
    ERROR("ERROR", 4),
    
    /**
     * 致命错误，系统可能无法继续运行
     */
    FATAL("FATAL", 5);

    private final String name;
    private final int severity;

    LogLevel(String name, int severity) {
        this.name = name;
        this.severity = severity;
    }

    /**
     * 根据字符串获取日志级别
     * @param levelName 日志级别名称
     * @return 对应的日志级别，如果不匹配则返回INFO
     */
    public static LogLevel fromString(String levelName) {
        if (levelName == null) {
            return INFO;
        }
        for (LogLevel level : values()) {
            if (level.name.equalsIgnoreCase(levelName.trim())) {
                return level;
            }
        }
        return INFO;
    }

    /**
     * 检查当前级别是否比目标级别更严重
     * @param level 目标级别
     * @return 如果当前级别严重程度大于等于目标级别则返回true
     */
    public boolean isMoreSevereThan(LogLevel level) {
        return this.severity >= level.severity;
    }
}
