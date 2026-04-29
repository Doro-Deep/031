package com.logsearch.security;

import com.logsearch.audit.AuditAction;
import com.logsearch.audit.AuditModule;
import com.logsearch.audit.AuditService;
import com.logsearch.model.Permission;
import com.logsearch.model.User;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * 权限切面
 * 实现统一的JWT认证和权限检查
 * 
 * 重要修改：
 * 1. 拦截所有Controller方法
 * 2. 白名单接口（登录、刷新）跳过认证
 * 3. 其他接口必须有@RequirePermission注解则检查权限
 * 4. 没有注解的接口只要求登录即可
 * 5. 记录审计日志
 */
@Slf4j
@Aspect
@Component
public class PermissionAspect {

    @Autowired
    private UserService userService;

    @Autowired
    private JwtTokenUtil jwtTokenUtil;

    @Autowired
    private AuditService auditService;

    /**
     * 白名单路径，不需要认证
     */
    private static final String[] WHITELIST_PATHS = {
        "/api/auth/login",
        "/api/auth/refresh",
        "/error"
    };

    /**
     * 定义切入点：所有Controller中的方法
     */
    @Pointcut("execution(* com.logsearch.controller..*(..))")
    public void controllerMethods() {
    }

    /**
     * 统一的权限检查
     * 拦截所有Controller方法
     */
    @Around("controllerMethods()")
    public Object checkPermission(ProceedingJoinPoint joinPoint) throws Throwable {
        long startTime = System.currentTimeMillis();
        
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        HttpServletRequest request = attributes != null ? attributes.getRequest() : null;
        
        if (request == null) {
            log.warn("无法获取请求对象");
            throw new SecurityException("无法处理请求");
        }

        String requestUri = request.getRequestURI();
        String requestMethod = request.getMethod();
        String clientIp = getClientIp(request);

        if (isWhitelistPath(requestUri)) {
            log.debug("白名单路径，跳过认证: {}", requestUri);
            return joinPoint.proceed();
        }

        String authorization = request.getHeader("Authorization");
        String token = null;
        
        if (authorization != null && authorization.startsWith("Bearer ")) {
            token = authorization.substring(7);
        }

        if (token == null || token.trim().isEmpty()) {
            log.warn("未找到Token，拒绝访问: {} {}", requestMethod, requestUri);
            throw new SecurityException("未授权访问，请先登录");
        }

        if (!jwtTokenUtil.validateToken(token)) {
            log.warn("Token无效或已过期: {} {}", requestMethod, requestUri);
            throw new SecurityException("Token无效或已过期，请重新登录");
        }

        User user = userService.getUserFromToken(token);
        if (user == null) {
            log.warn("Token有效但用户不存在: {} {}", requestMethod, requestUri);
            throw new SecurityException("用户不存在");
        }

        if (!Boolean.TRUE.equals(user.getActive())) {
            log.warn("账号已被禁用: {} - {} {}", user.getUsername(), requestMethod, requestUri);
            throw new SecurityException("账号已被禁用，请联系管理员");
        }

        if (Boolean.TRUE.equals(user.getLocked())) {
            log.warn("账号已被锁定: {} - {} {}", user.getUsername(), requestMethod, requestUri);
            throw new SecurityException("账号已被锁定，请稍后再试");
        }

        RequirePermission annotation = getRequirePermissionAnnotation(joinPoint);
        if (annotation != null && annotation.value().length > 0) {
            Permission[] requiredPermissions = annotation.value();
            
            boolean hasPermission;
            if (annotation.requireAll()) {
                hasPermission = Arrays.stream(requiredPermissions)
                    .allMatch(user::hasPermission);
            } else {
                hasPermission = Arrays.stream(requiredPermissions)
                    .anyMatch(user::hasPermission);
            }
            
            if (!hasPermission) {
                log.warn("用户 {} 无权限执行操作，需要权限: {}", 
                    user.getUsername(), Arrays.toString(requiredPermissions));
                
                auditService.recordFailure(
                    user,
                    null,
                    null,
                    "权限被拒绝",
                    "需要权限: " + Arrays.toString(requiredPermissions),
                    clientIp,
                    requestUri
                );
                
                throw new SecurityException("无权限执行此操作");
            }
        }

        log.debug("权限检查通过，用户: {} - {} {}", user.getUsername(), requestMethod, requestUri);
        
        request.setAttribute("currentUser", user);

        Object result = null;
        Throwable exception = null;
        
        try {
            result = joinPoint.proceed();
            return result;
        } catch (Throwable e) {
            exception = e;
            throw e;
        } finally {
            long durationMs = System.currentTimeMillis() - startTime;
            
            try {
                AuditAction action = determineAuditAction(requestUri, requestMethod);
                AuditModule module = determineAuditModule(requestUri);
                
                if (action != null && module != null) {
                    String description = buildDescription(requestUri, requestMethod, joinPoint);
                    
                    auditService.record(
                        user,
                        action,
                        module,
                        description,
                        null,
                        exception == null,
                        exception != null ? exception.getMessage() : null,
                        clientIp,
                        requestUri,
                        requestMethod,
                        durationMs
                    );
                }
            } catch (Exception e) {
                log.warn("记录审计日志失败", e);
            }
        }
    }

    /**
     * 获取RequirePermission注解
     */
    private RequirePermission getRequirePermissionAnnotation(ProceedingJoinPoint joinPoint) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        
        if (method.isAnnotationPresent(RequirePermission.class)) {
            return method.getAnnotation(RequirePermission.class);
        }
        
        Class<?> targetClass = joinPoint.getTarget().getClass();
        if (targetClass.isAnnotationPresent(RequirePermission.class)) {
            return targetClass.getAnnotation(RequirePermission.class);
        }
        
        return null;
    }

    /**
     * 检查是否是白名单路径
     */
    private boolean isWhitelistPath(String uri) {
        if (uri == null) {
            return false;
        }
        for (String pattern : WHITELIST_PATHS) {
            if (uri.contains(pattern)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 获取客户端IP
     */
    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("HTTP_CLIENT_IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("HTTP_X_FORWARDED_FOR");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        if (ip != null && ip.contains(",")) {
            ip = ip.split(",")[0].trim();
        }
        return ip;
    }

    /**
     * 根据URI确定审计操作类型
     */
    private AuditAction determineAuditAction(String uri, String method) {
        if (uri == null) return null;
        
        String lowerUri = uri.toLowerCase();
        
        if (lowerUri.contains("/auth/login")) {
            return AuditAction.LOGIN;
        }
        if (lowerUri.contains("/auth/me")) {
            return AuditAction.SYSTEM_VIEW_STATUS;
        }
        if (lowerUri.contains("/auth/change-password")) {
            return AuditAction.CHANGE_PASSWORD;
        }
        if (lowerUri.contains("/auth/users")) {
            if ("POST".equals(method)) return AuditAction.USER_CREATE;
            if ("DELETE".equals(method)) return AuditAction.USER_DELETE;
            return AuditAction.USER_UPDATE;
        }
        if (lowerUri.contains("/unlock")) {
            return AuditAction.USER_UNLOCK;
        }
        
        if (lowerUri.contains("/logs/ingest")) {
            return AuditAction.LOG_INGEST;
        }
        if (lowerUri.contains("/logs/search")) {
            return AuditAction.LOG_SEARCH;
        }
        if (lowerUri.contains("/logs/trace")) {
            return AuditAction.LOG_SEARCH;
        }
        
        if (lowerUri.contains("/export/task")) {
            if ("DELETE".equals(method)) return null;
            return AuditAction.LOG_EXPORT;
        }
        if (lowerUri.contains("/export/download")) {
            return AuditAction.LOG_EXPORT;
        }
        if (lowerUri.contains("/export/sync")) {
            return AuditAction.LOG_EXPORT;
        }
        
        if (lowerUri.contains("/maintenance/status")) {
            return AuditAction.SYSTEM_VIEW_STATUS;
        }
        if (lowerUri.contains("/maintenance/index-stats")) {
            return AuditAction.SYSTEM_VIEW_STATUS;
        }
        if (lowerUri.contains("/maintenance/shard-stats")) {
            return AuditAction.SYSTEM_VIEW_STATUS;
        }
        if (lowerUri.contains("/maintenance/optimization-history")) {
            return AuditAction.SYSTEM_VIEW_STATUS;
        }
        if (lowerUri.contains("/maintenance/cleanup-history")) {
            return AuditAction.SYSTEM_VIEW_STATUS;
        }
        if (lowerUri.contains("/maintenance/index-service-status")) {
            return AuditAction.SYSTEM_VIEW_STATUS;
        }
        if (lowerUri.contains("/maintenance/run")) {
            return AuditAction.INDEX_MAINTENANCE;
        }
        if (lowerUri.contains("/maintenance/optimize")) {
            return AuditAction.INDEX_OPTIMIZE;
        }
        if (lowerUri.contains("/maintenance/commit")) {
            return AuditAction.INDEX_COMMIT;
        }
        
        return null;
    }

    /**
     * 根据URI确定审计模块
     */
    private AuditModule determineAuditModule(String uri) {
        if (uri == null) return null;
        
        String lowerUri = uri.toLowerCase();
        
        if (lowerUri.contains("/auth")) {
            return AuditModule.AUTH;
        }
        if (lowerUri.contains("/logs")) {
            return AuditModule.LOG;
        }
        if (lowerUri.contains("/export")) {
            return AuditModule.EXPORT;
        }
        if (lowerUri.contains("/maintenance")) {
            return AuditModule.INDEX;
        }
        
        return AuditModule.SYSTEM;
    }

    /**
     * 构建操作描述
     */
    private String buildDescription(String uri, String method, ProceedingJoinPoint joinPoint) {
        if (uri == null) return "";
        
        String lowerUri = uri.toLowerCase();
        
        if (lowerUri.contains("/auth/login")) {
            return "用户登录";
        }
        if (lowerUri.contains("/auth/me")) {
            return "获取当前用户信息";
        }
        if (lowerUri.contains("/auth/change-password")) {
            return "修改密码";
        }
        if (lowerUri.contains("/auth/users")) {
            if ("POST".equals(method)) return "创建用户";
            if ("DELETE".equals(method)) return "删除用户";
            return "更新用户信息";
        }
        if (lowerUri.contains("/unlock")) {
            return "解锁用户";
        }
        
        if (lowerUri.contains("/logs/ingest")) {
            return "接入日志数据";
        }
        if (lowerUri.contains("/logs/search")) {
            return "搜索日志";
        }
        if (lowerUri.contains("/logs/trace")) {
            return "按TraceID查询日志";
        }
        
        if (lowerUri.contains("/export/task")) {
            return "创建导出任务";
        }
        if (lowerUri.contains("/export/download")) {
            return "下载导出文件";
        }
        
        if (lowerUri.contains("/maintenance/run")) {
            return "执行索引维护";
        }
        if (lowerUri.contains("/maintenance/optimize")) {
            return "优化索引";
        }
        if (lowerUri.contains("/maintenance/commit")) {
            return "提交索引";
        }
        
        return method + " " + uri;
    }
}
