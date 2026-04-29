package com.logsearch.model;

import lombok.Getter;

/**
 * 权限枚举
 * 定义系统中所有可能的权限项
 */
@Getter
public enum Permission {
    
    /**
     * 查看日志基本权限
     */
    VIEW_LOGS("view:logs", "查看日志"),
    
    /**
     * 搜索日志权限
     */
    SEARCH_LOGS("search:logs", "搜索日志"),
    
    /**
     * 查看统计信息权限
     */
    VIEW_STATISTICS("view:statistics", "查看统计"),
    
    /**
     * 导出日志权限
     */
    EXPORT_LOGS("export:logs", "导出日志"),
    
    /**
     * 删除日志权限
     */
    DELETE_LOGS("delete:logs", "删除日志"),
    
    /**
     * 管理索引权限
     */
    MANAGE_INDEX("manage:index", "管理索引"),
    
    /**
     * 查看异常详情权限
     */
    VIEW_EXCEPTIONS("view:exceptions", "查看异常"),
    
    /**
     * 管理用户权限
     */
    MANAGE_USERS("manage:users", "管理用户"),
    
    /**
     * 管理角色权限
     */
    MANAGE_ROLES("manage:roles", "管理角色"),
    
    /**
     * 系统配置权限
     */
    SYSTEM_CONFIG("system:config", "系统配置"),
    
    /**
     * 查看审计日志权限
     */
    VIEW_AUDIT_LOGS("view:audit", "查看审计日志");

    private final String code;
    private final String description;

    Permission(String code, String description) {
        this.code = code;
        this.description = description;
    }

    /**
     * 根据权限代码获取权限
     * @param code 权限代码
     * @return 对应的权限，如果不匹配则返回null
     */
    public static Permission fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (Permission permission : values()) {
            if (permission.code.equalsIgnoreCase(code.trim())) {
                return permission;
            }
        }
        return null;
    }
}
