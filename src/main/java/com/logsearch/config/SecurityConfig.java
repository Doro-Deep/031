package com.logsearch.config;

import com.logsearch.model.Permission;
import com.logsearch.model.User;
import com.logsearch.security.JwtTokenUtil;
import com.logsearch.security.UserService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * 安全配置类
 * 配置CORS、拦截器等
 */
@Slf4j
@Configuration
public class SecurityConfig implements WebMvcConfigurer {

    @Autowired
    private JwtTokenUtil jwtTokenUtil;

    @Autowired
    private UserService userService;

    /**
     * 配置CORS
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
            .allowedOriginPatterns("*")
            .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
            .allowedHeaders("*")
            .allowCredentials(true)
            .maxAge(3600);
    }

    /**
     * 配置拦截器
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new JwtInterceptor())
            .addPathPatterns("/api/**")
            .excludePathPatterns("/api/auth/login")
            .excludePathPatterns("/api/auth/refresh");
    }

    /**
     * JWT拦截器
     * 验证Token并将用户信息注入请求属性
     */
    private class JwtInterceptor implements HandlerInterceptor {

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) 
                throws Exception {
            
            if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
                return true;
            }

            String requestUri = request.getRequestURI();
            
            if (requestUri.contains("/api/auth/login") || 
                requestUri.contains("/api/auth/refresh")) {
                return true;
            }

            String authorization = request.getHeader("Authorization");
            
            if (authorization == null || !authorization.startsWith("Bearer ")) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"code\":401,\"message\":\"未授权访问，请先登录\"}");
                return false;
            }

            String token = authorization.substring(7);
            
            if (!jwtTokenUtil.validateToken(token)) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"code\":401,\"message\":\"Token无效或已过期\"}");
                return false;
            }

            User user = userService.getUserFromToken(token);
            
            if (user == null) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"code\":401,\"message\":\"用户不存在\"}");
                return false;
            }

            if (!Boolean.TRUE.equals(user.getActive())) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"code\":403,\"message\":\"账号已被禁用\"}");
                return false;
            }

            if (Boolean.TRUE.equals(user.getLocked())) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"success\":false,\"code\":403,\"message\":\"账号已被锁定\"}");
                return false;
            }

            request.setAttribute("currentUser", user);
            
            return true;
        }
    }
}
