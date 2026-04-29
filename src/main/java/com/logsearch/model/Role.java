package com.logsearch.model;

import lombok.Getter;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * 角色枚举
 * 定义系统的权限分级，采用三级权限模型
 */
@Getter
public enum Role {
    
    /**
     * 访客（只读）
     * 最低权限，只能查看公开的日志信息
     */
    GUEST("GUEST", 1, 
        new HashSet<>(Arrays.asList(
            Permission.VIEW_LOGS,
            Permission.SEARCH_LOGS,
            Permission.VIEW_STATISTICS
        ))
    ),
    
    /**
     * 操作员（读写）
     * 中等权限，可以操作日志相关功能，但不能管理用户
     */
    OPERATOR("OPERATOR", 2,
        new HashSet<>(Arrays.asList(
            Permission.VIEW_LOGS,
            Permission.SEARCH_LOGS,
            Permission.VIEW_STATISTICS,
            Permission.EXPORT_LOGS,
            Permission.DELETE_LOGS,
            Permission.MANAGE_INDEX,
            Permission.VIEW_EXCEPTIONS
        ))
    ),
    
    /**
     * 管理员（全权限）
     * 最高权限，拥有系统的所有操作权限
     */
    ADMIN("ADMIN", 3,
        new HashSet<>(Arrays.asList(
            Permission.VIEW_LOGS,
            Permission.SEARCH_LOGS,
            Permission.VIEW_STATISTICS,
            Permission.EXPORT_LOGS,
            Permission.DELETE_LOGS,
            Permission.MANAGE_INDEX,
            Permission.VIEW_EXCEPTIONS,
            Permission.MANAGE_USERS,
            Permission.MANAGE_ROLES,
            Permission.SYSTEM_CONFIG,
            Permission.VIEW_AUDIT_LOGS
        ))
    );

    private final String name;
    private final int level;
    private final Set<Permission> permissions;

    Role(String name, int level, Set<Permission> permissions) {
        this.name = name;
        this.level = level;
        this.permissions = permissions;
    }

    /**
     * 根据角色名称获取角色
     * @param roleName 角色名称
     * @return 对应的角色，如果不匹配则返回GUEST
     */
    public static Role fromString(String roleName) {
        if (roleName == null) {
            return GUEST;
        }
        for (Role role : values()) {
            if (role.name.equalsIgnoreCase(roleName.trim())) {
                return role;
            }
        }
        return GUEST;
    }

    /**
     * 检查当前角色是否拥有指定权限
     * @param permission 权限
     * @return 如果拥有该权限返回true
     */
    public boolean hasPermission(Permission permission) {
        return permissions.contains(permission);
    }

    /**
     * 检查当前角色级别是否高于目标角色
     * @param role 目标角色
     * @return 如果当前角色级别更高返回true
     */
    public boolean isHigherThan(Role role) {
        return this.level > role.level;
    }

    /**
     * 检查当前角色级别是否等于或高于目标角色
     * @param role 目标角色
     * @return 如果当前角色级别等于或更高返回true
     */
    public boolean isAtLeast(Role role) {
        return this.level >= role.level;
    }
}
