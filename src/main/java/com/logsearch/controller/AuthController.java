package com.logsearch.controller;

import com.logsearch.model.ApiResponse;
import com.logsearch.model.Permission;
import com.logsearch.model.Role;
import com.logsearch.model.User;
import com.logsearch.security.JwtTokenUtil;
import com.logsearch.security.RequirePermission;
import com.logsearch.security.UserService;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 认证控制器
 * 提供登录、登出、用户管理等接口
 */
@Slf4j
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Autowired
    private UserService userService;

    @Autowired
    private JwtTokenUtil jwtTokenUtil;

    /**
     * 用户登录
     */
    @PostMapping("/login")
    public ApiResponse<UserService.LoginResult> login(@RequestBody LoginRequest request) {
        if (request == null || request.getUsername() == null || request.getPassword() == null) {
            return ApiResponse.badRequest("用户名和密码不能为空");
        }

        UserService.LoginResult result = userService.login(request.getUsername(), request.getPassword());
        
        if (result.isSuccess()) {
            return ApiResponse.success(result, "登录成功");
        } else {
            return ApiResponse.unauthorized(result.getMessage());
        }
    }

    /**
     * 刷新Token
     */
    @PostMapping("/refresh")
    public ApiResponse<String> refreshToken(@RequestHeader("Authorization") String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return ApiResponse.unauthorized("无效的Token");
        }

        String token = authorization.substring(7);
        String newToken = jwtTokenUtil.refreshToken(token);
        
        if (newToken != null) {
            return ApiResponse.success(newToken, "Token刷新成功");
        } else {
            return ApiResponse.unauthorized("Token无效或已过期");
        }
    }

    /**
     * 获取当前用户信息
     */
    @GetMapping("/me")
    public ApiResponse<UserInfo> getCurrentUser(@RequestAttribute("currentUser") User user) {
        if (user == null) {
            return ApiResponse.unauthorized("未登录");
        }

        UserInfo info = UserInfo.builder()
            .id(user.getId())
            .username(user.getUsername())
            .displayName(user.getDisplayName())
            .email(user.getEmail())
            .role(user.getRole().getName())
            .roleLevel(user.getRole().getLevel())
            .permissions(user.getAllPermissions())
            .active(user.getActive())
            .lastLoginTime(user.getLastLoginTime())
            .build();

        return ApiResponse.success(info);
    }

    /**
     * 修改密码
     */
    @PostMapping("/change-password")
    public ApiResponse<String> changePassword(
            @RequestAttribute("currentUser") User user,
            @RequestBody ChangePasswordRequest request) {
        
        if (request == null || request.getOldPassword() == null || request.getNewPassword() == null) {
            return ApiResponse.badRequest("参数不完整");
        }

        boolean success = userService.changePassword(
            user.getUsername(),
            request.getOldPassword(),
            request.getNewPassword()
        );

        if (success) {
            return ApiResponse.success("密码修改成功");
        } else {
            return ApiResponse.badRequest("密码修改失败，请检查原密码是否正确");
        }
    }

    /**
     * 获取所有用户列表（管理员权限）
     */
    @GetMapping("/users")
    @RequirePermission(Permission.MANAGE_USERS)
    public ApiResponse<List<User>> getAllUsers() {
        List<User> users = userService.getAllUsers();
        return ApiResponse.success(users);
    }

    /**
     * 创建新用户（管理员权限）
     */
    @PostMapping("/users")
    @RequirePermission(Permission.MANAGE_USERS)
    public ApiResponse<UserService.CreateUserResult> createUser(
            @RequestAttribute("currentUser") User creator,
            @RequestBody CreateUserRequest request) {
        
        if (request == null || request.getUsername() == null || request.getPassword() == null) {
            return ApiResponse.badRequest("参数不完整");
        }

        User newUser = User.builder()
            .username(request.getUsername())
            .password(request.getPassword())
            .displayName(request.getDisplayName())
            .email(request.getEmail())
            .role(request.getRole() != null ? Role.fromString(request.getRole()) : Role.GUEST)
            .build();

        UserService.CreateUserResult result = userService.createUser(newUser, creator);
        
        if (result.isSuccess()) {
            return ApiResponse.success(result, "用户创建成功");
        } else {
            return ApiResponse.badRequest(result.getMessage());
        }
    }

    /**
     * 删除用户（管理员权限）
     */
    @DeleteMapping("/users/{username}")
    @RequirePermission(Permission.MANAGE_USERS)
    public ApiResponse<String> deleteUser(
            @RequestAttribute("currentUser") User operator,
            @PathVariable String username) {
        
        boolean success = userService.deleteUser(username, operator);
        
        if (success) {
            return ApiResponse.success("用户删除成功");
        } else {
            return ApiResponse.badRequest("用户删除失败");
        }
    }

    /**
     * 解锁用户（管理员权限）
     */
    @PostMapping("/users/{username}/unlock")
    @RequirePermission(Permission.MANAGE_USERS)
    public ApiResponse<String> unlockUser(@PathVariable String username) {
        boolean success = userService.unlockUser(username);
        
        if (success) {
            return ApiResponse.success("用户已解锁");
        } else {
            return ApiResponse.badRequest("用户解锁失败");
        }
    }

    /**
     * 登录请求
     */
    @Data
    public static class LoginRequest {
        private String username;
        private String password;
    }

    /**
     * 修改密码请求
     */
    @Data
    public static class ChangePasswordRequest {
        private String oldPassword;
        private String newPassword;
    }

    /**
     * 创建用户请求
     */
    @Data
    public static class CreateUserRequest {
        private String username;
        private String password;
        private String displayName;
        private String email;
        private String role;
    }

    /**
     * 用户信息响应
     */
    @lombok.Builder
    @lombok.Data
    public static class UserInfo {
        private String id;
        private String username;
        private String displayName;
        private String email;
        private String role;
        private int roleLevel;
        private java.util.Set<Permission> permissions;
        private Boolean active;
        private java.time.LocalDateTime lastLoginTime;
    }
}
