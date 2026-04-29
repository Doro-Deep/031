package com.logsearch.security;

import com.logsearch.model.Permission;

import java.lang.annotation.*;

/**
 * 权限要求注解
 * 用于标记方法需要特定权限才能访问
 * 可以通过AOP切面实现权限检查
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePermission {
    
    /**
     * 需要的权限列表
     * 默认为空，表示只需要登录即可
     */
    Permission[] value() default {};
    
    /**
     * 是否需要所有权限都满足
     * true: 需要所有权限（AND关系）
     * false: 只要有一个权限即可（OR关系）
     */
    boolean requireAll() default false;
    
    /**
     * 描述
     */
    String description() default "";
}
