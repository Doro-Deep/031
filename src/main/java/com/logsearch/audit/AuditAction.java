package com.logsearch.audit;

import lombok.Getter;

/**
 * 审计操作类型枚举
 */
@Getter
public enum AuditAction {

    LOGIN("登录", "用户登录系统"),
    LOGOUT("登出", "用户退出系统"),
    CHANGE_PASSWORD("修改密码", "用户修改密码"),
    
    LOG_INGEST("日志接入", "接入日志数据"),
    LOG_SEARCH("日志搜索", "搜索日志"),
    LOG_EXPORT("日志导出", "导出日志"),
    LOG_DELETE("日志删除", "删除日志"),
    
    INDEX_OPTIMIZE("索引优化", "优化索引"),
    INDEX_COMMIT("索引提交", "提交索引"),
    INDEX_CLEANUP("索引清理", "清理过期索引"),
    INDEX_MAINTENANCE("索引维护", "执行完整维护"),
    
    USER_CREATE("创建用户", "创建新用户"),
    USER_UPDATE("更新用户", "更新用户信息"),
    USER_DELETE("删除用户", "删除用户"),
    USER_UNLOCK("解锁用户", "解锁被锁定用户"),
    
    SYSTEM_CONFIG("系统配置", "修改系统配置"),
    SYSTEM_VIEW_STATUS("查看状态", "查看系统状态");

    private final String name;
    private final String description;

    AuditAction(String name, String description) {
        this.name = name;
        this.description = description;
    }
}
