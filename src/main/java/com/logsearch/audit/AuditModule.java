package com.logsearch.audit;

import lombok.Getter;

/**
 * 审计模块枚举
 */
@Getter
public enum AuditModule {

    AUTH("认证模块", "用户认证和授权"),
    LOG("日志模块", "日志接入和搜索"),
    INDEX("索引模块", "索引管理和维护"),
    USER("用户模块", "用户管理"),
    EXPORT("导出模块", "日志导出"),
    SYSTEM("系统模块", "系统配置和管理");

    private final String name;
    private final String description;

    AuditModule(String name, String description) {
        this.name = name;
        this.description = description;
    }
}
