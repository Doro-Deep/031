package com.logsearch.model;

import lombok.Builder;
import lombok.Data;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * 用户模型
 * 表示系统用户，包含认证和授权信息
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class User {

    /**
     * 用户唯一标识符
     */
    private String id;

    /**
     * 用户名，用于登录
     */
    private String username;

    /**
     * 密码（加密存储）
     */
    private String password;

    /**
     * 用户显示名称
     */
    private String displayName;

    /**
     * 电子邮箱
     */
    private String email;

    /**
     * 用户角色
     */
    private Role role;

    /**
     * 额外的权限集合（在角色权限基础上增加）
     */
    private Set<Permission> extraPermissions;

    /**
     * 限制访问的应用列表
     * 如果不为空，用户只能访问列表中的应用日志
     */
    private Set<String> allowedApplications;

    /**
     * 限制访问的模块列表
     * 如果不为空，用户只能访问列表中的模块日志
     */
    private Set<String> allowedModules;

    /**
     * 账号是否激活
     */
    @Builder.Default
    private Boolean active = true;

    /**
     * 账号是否锁定
     */
    @Builder.Default
    private Boolean locked = false;

    /**
     * 登录失败次数
     */
    @Builder.Default
    private Integer failedLoginAttempts = 0;

    /**
     * 最后登录时间
     */
    private LocalDateTime lastLoginTime;

    /**
     * 最后登录IP
     */
    private String lastLoginIp;

    /**
     * 密码最后修改时间
     */
    private LocalDateTime passwordChangedAt;

    /**
     * 密码过期时间
     */
    private LocalDateTime passwordExpiresAt;

    /**
     * 创建时间
     */
    private LocalDateTime createdAt;

    /**
     * 更新时间
     */
    private LocalDateTime updatedAt;

    /**
     * 创建者ID
     */
    private String createdBy;

    /**
     * 检查用户是否拥有指定权限
     * 优先检查角色权限，然后检查额外权限
     * @param permission 权限
     * @return 如果拥有该权限返回true
     */
    public boolean hasPermission(Permission permission) {
        if (permission == null) {
            return false;
        }
        
        if (role != null && role.hasPermission(permission)) {
            return true;
        }
        
        if (extraPermissions != null && extraPermissions.contains(permission)) {
            return true;
        }
        
        return false;
    }

    /**
     * 检查用户是否可以访问指定应用
     * @param application 应用名称
     * @return 如果可以访问返回true
     */
    public boolean canAccessApplication(String application) {
        if (allowedApplications == null || allowedApplications.isEmpty()) {
            return true;
        }
        return application != null && allowedApplications.contains(application);
    }

    /**
     * 检查用户是否可以访问指定模块
     * @param module 模块名称
     * @return 如果可以访问返回true
     */
    public boolean canAccessModule(String module) {
        if (allowedModules == null || allowedModules.isEmpty()) {
            return true;
        }
        return module != null && allowedModules.contains(module);
    }

    /**
     * 检查账号是否可以登录
     * @return 如果账号可以登录返回true
     */
    public boolean canLogin() {
        return Boolean.TRUE.equals(active) && 
               Boolean.FALSE.equals(locked) && 
               !isPasswordExpired();
    }

    /**
     * 检查密码是否过期
     * @return 如果密码已过期返回true
     */
    public boolean isPasswordExpired() {
        if (passwordExpiresAt == null) {
            return false;
        }
        return LocalDateTime.now().isAfter(passwordExpiresAt);
    }

    /**
     * 获取用户的所有权限（角色权限 + 额外权限）
     * @return 权限集合
     */
    public Set<Permission> getAllPermissions() {
        Set<Permission> allPermissions = new java.util.HashSet<>();
        if (role != null) {
            allPermissions.addAll(role.getPermissions());
        }
        if (extraPermissions != null) {
            allPermissions.addAll(extraPermissions);
        }
        return allPermissions;
    }
}
