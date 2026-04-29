package com.logsearch.security;

import com.logsearch.model.Permission;
import com.logsearch.model.User;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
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
 * 实现方法级的权限检查，拦截带有@RequirePermission注解的方法
 */
@Slf4j
@Aspect
@Component
public class PermissionAspect {

    @Autowired
    private UserService userService;

    @Autowired
    private JwtTokenUtil jwtTokenUtil;

    /**
     * 权限检查拦截
     * @param joinPoint 切入点
     * @return 方法执行结果
     * @throws Throwable 异常
     */
    @Around("@annotation(com.logsearch.security.RequirePermission) " +
              "|| @within(com.logsearch.security.RequirePermission)")
    public Object checkPermission(ProceedingJoinPoint joinPoint) throws Throwable {
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        HttpServletRequest request = attributes != null ? attributes.getRequest() : null;
        
        if (request == null) {
            log.warn("无法获取请求对象，拒绝访问");
            throw new SecurityException("无权限访问");
        }

        String authorization = request.getHeader("Authorization");
        String token = null;
        
        if (authorization != null && authorization.startsWith("Bearer ")) {
            token = authorization.substring(7);
        }

        if (token == null || token.trim().isEmpty()) {
            log.warn("未找到Token，拒绝访问");
            throw new SecurityException("未授权访问，请先登录");
        }

        User user = userService.getUserFromToken(token);
        if (user == null) {
            log.warn("Token无效或用户不存在");
            throw new SecurityException("Token无效，请重新登录");
        }

        RequirePermission annotation = getRequirePermissionAnnotation(joinPoint);
        if (annotation != null) {
            Permission[] requiredPermissions = annotation.value();
            
            if (requiredPermissions.length > 0) {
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
                    throw new SecurityException("无权限执行此操作");
                }
            }
        }

        log.debug("权限检查通过，用户: {}", user.getUsername());
        
        request.setAttribute("currentUser", user);
        
        return joinPoint.proceed();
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
}
