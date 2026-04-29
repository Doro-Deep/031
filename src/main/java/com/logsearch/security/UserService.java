package com.logsearch.security;

import com.logsearch.model.Permission;
import com.logsearch.model.Role;
import com.logsearch.model.User;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户服务
 * 负责用户的增删改查、认证、授权
 * 支持三级权限模型：GUEST、OPERATOR、ADMIN
 */
@Slf4j
@Service
public class UserService {

    @Autowired
    private JwtTokenUtil jwtTokenUtil;

    /**
     * 密码编码器
     */
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /**
     * 用户存储（内存存储）
     * key: 用户名, value: 用户对象
     */
    private final ConcurrentHashMap<String, User> users = new ConcurrentHashMap<>();

    /**
     * 登录失败次数限制
     */
    private static final int MAX_FAILED_ATTEMPTS = 5;

    /**
     * 锁定时间（分钟）
     */
    private static final int LOCK_MINUTES = 30;

    @PostConstruct
    public void init() {
        log.info("初始化用户服务...");
        
        createDefaultUsers();
        
        log.info("用户服务初始化完成，共 {} 个用户", users.size());
    }

    /**
     * 创建默认用户
     */
    private void createDefaultUsers() {
        if (!users.containsKey("admin")) {
            User admin = User.builder()
                .id(UUID.randomUUID().toString())
                .username("admin")
                .password(passwordEncoder.encode("admin123"))
                .displayName("系统管理员")
                .email("admin@example.com")
                .role(Role.ADMIN)
                .active(true)
                .locked(false)
                .createdAt(LocalDateTime.now())
                .createdBy("system")
                .build();
            users.put("admin", admin);
            log.info("创建默认管理员账号: admin / admin123");
        }
        
        if (!users.containsKey("operator")) {
            User operator = User.builder()
                .id(UUID.randomUUID().toString())
                .username("operator")
                .password(passwordEncoder.encode("operator123"))
                .displayName("日志操作员")
                .email("operator@example.com")
                .role(Role.OPERATOR)
                .active(true)
                .locked(false)
                .createdAt(LocalDateTime.now())
                .createdBy("system")
                .build();
            users.put("operator", operator);
            log.info("创建默认操作员账号: operator / operator123");
        }
        
        if (!users.containsKey("guest")) {
            User guest = User.builder()
                .id(UUID.randomUUID().toString())
                .username("guest")
                .password(passwordEncoder.encode("guest123"))
                .displayName("访客")
                .email("guest@example.com")
                .role(Role.GUEST)
                .active(true)
                .locked(false)
                .createdAt(LocalDateTime.now())
                .createdBy("system")
                .build();
            users.put("guest", guest);
            log.info("创建默认访客账号: guest / guest123");
        }
    }

    /**
     * 用户登录
     * @param username 用户名
     * @param password 密码
     * @return 登录结果（包含Token）
     */
    public LoginResult login(String username, String password) {
        if (username == null || username.trim().isEmpty()) {
            return LoginResult.builder()
                .success(false)
                .message("用户名不能为空")
                .build();
        }
        
        if (password == null || password.isEmpty()) {
            return LoginResult.builder()
                .success(false)
                .message("密码不能为空")
                .build();
        }

        User user = users.get(username.trim().toLowerCase());
        
        if (user == null) {
            log.warn("登录失败，用户不存在: {}", username);
            return LoginResult.builder()
                .success(false)
                .message("用户名或密码错误")
                .build();
        }

        if (Boolean.TRUE.equals(user.getLocked())) {
            log.warn("登录失败，账号已锁定: {}", username);
            return LoginResult.builder()
                .success(false)
                .message("账号已锁定，请稍后再试或联系管理员")
                .build();
        }

        if (Boolean.FALSE.equals(user.getActive())) {
            log.warn("登录失败，账号已禁用: {}", username);
            return LoginResult.builder()
                .success(false)
                .message("账号已禁用，请联系管理员")
                .build();
        }

        if (!passwordEncoder.matches(password, user.getPassword())) {
            int failedAttempts = user.getFailedLoginAttempts() + 1;
            user.setFailedLoginAttempts(failedAttempts);
            
            if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
                user.setLocked(true);
                log.warn("账号因多次登录失败被锁定: {}", username);
            }
            
            users.put(user.getUsername(), user);
            
            log.warn("登录失败，密码错误: {}", username);
            return LoginResult.builder()
                .success(false)
                .message("用户名或密码错误，剩余尝试次数: " + (MAX_FAILED_ATTEMPTS - failedAttempts))
                .build();
        }

        user.setFailedLoginAttempts(0);
        user.setLastLoginTime(LocalDateTime.now());
        users.put(user.getUsername(), user);

        Map<String, Object> extraClaims = new HashMap<>();
        extraClaims.put("userId", user.getId());
        extraClaims.put("displayName", user.getDisplayName());
        extraClaims.put("roleLevel", user.getRole().getLevel());

        String token = jwtTokenUtil.generateToken(
            user.getUsername(),
            user.getRole().getName(),
            extraClaims
        );

        log.info("用户登录成功: {}", username);
        
        return LoginResult.builder()
            .success(true)
            .message("登录成功")
            .token(token)
            .username(user.getUsername())
            .displayName(user.getDisplayName())
            .role(user.getRole().getName())
            .permissions(new ArrayList<>(user.getAllPermissions()))
            .build();
    }

    /**
     * 登出
     * @param username 用户名
     */
    public void logout(String username) {
        if (username == null) {
            return;
        }
        
        log.info("用户登出: {}", username);
    }

    /**
     * 根据用户名获取用户
     * @param username 用户名
     * @return 用户对象
     */
    public User getUserByUsername(String username) {
        if (username == null) {
            return null;
        }
        return users.get(username.trim().toLowerCase());
    }

    /**
     * 验证Token并获取用户
     * @param token JWT Token
     * @return 用户对象
     */
    public User getUserFromToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            return null;
        }

        if (!jwtTokenUtil.validateToken(token)) {
            return null;
        }

        String username = jwtTokenUtil.getUsernameFromToken(token);
        if (username == null) {
            return null;
        }

        return getUserByUsername(username);
    }

    /**
     * 创建新用户
     * @param user 用户信息（密码为明文）
     * @param creator 创建者
     * @return 创建结果
     */
    public CreateUserResult createUser(User user, User creator) {
        if (user == null) {
            return CreateUserResult.builder()
                .success(false)
                .message("用户信息不能为空")
                .build();
        }
        
        if (user.getUsername() == null || user.getUsername().trim().isEmpty()) {
            return CreateUserResult.builder()
                .success(false)
                .message("用户名不能为空")
                .build();
        }

        String username = user.getUsername().trim().toLowerCase();
        
        if (users.containsKey(username)) {
            return CreateUserResult.builder()
                .success(false)
                .message("用户名已存在")
                .build();
        }

        if (user.getPassword() == null || user.getPassword().length() < 6) {
            return CreateUserResult.builder()
                .success(false)
                .message("密码长度不能少于6位")
                .build();
        }

        if (user.getRole() == null) {
            user.setRole(Role.GUEST);
        }

        if (creator != null && !creator.getRole().isAtLeast(Role.ADMIN)) {
            if (user.getRole().isAtLeast(Role.ADMIN)) {
                return CreateUserResult.builder()
                    .success(false)
                    .message("无权限创建管理员账号")
                    .build();
            }
        }

        User newUser = User.builder()
            .id(UUID.randomUUID().toString())
            .username(username)
            .password(passwordEncoder.encode(user.getPassword()))
            .displayName(user.getDisplayName() != null ? user.getDisplayName() : username)
            .email(user.getEmail())
            .role(user.getRole())
            .extraPermissions(user.getExtraPermissions())
            .allowedApplications(user.getAllowedApplications())
            .allowedModules(user.getAllowedModules())
            .active(true)
            .locked(false)
            .failedLoginAttempts(0)
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .createdBy(creator != null ? creator.getUsername() : "system")
            .build();

        users.put(username, newUser);
        
        log.info("创建新用户: {} (角色: {})", username, newUser.getRole().getName());
        
        return CreateUserResult.builder()
            .success(true)
            .message("用户创建成功")
            .user(newUser)
            .build();
    }

    /**
     * 更新用户信息
     */
    public boolean updateUser(String username, User updates, User operator) {
        if (username == null || updates == null) {
            return false;
        }

        User existing = users.get(username.trim().toLowerCase());
        if (existing == null) {
            return false;
        }

        if (operator != null && !operator.getRole().isAtLeast(Role.ADMIN)) {
            if (!operator.getUsername().equals(existing.getUsername())) {
                log.warn("无权限更新其他用户信息: {}", operator.getUsername());
                return false;
            }
        }

        if (updates.getDisplayName() != null) {
            existing.setDisplayName(updates.getDisplayName());
        }
        if (updates.getEmail() != null) {
            existing.setEmail(updates.getEmail());
        }
        if (updates.getExtraPermissions() != null) {
            existing.setExtraPermissions(updates.getExtraPermissions());
        }
        if (updates.getAllowedApplications() != null) {
            existing.setAllowedApplications(updates.getAllowedApplications());
        }
        if (updates.getAllowedModules() != null) {
            existing.setAllowedModules(updates.getAllowedModules());
        }
        if (updates.getActive() != null) {
            existing.setActive(updates.getActive());
        }
        
        existing.setUpdatedAt(LocalDateTime.now());
        users.put(existing.getUsername(), existing);
        
        log.info("更新用户信息: {}", existing.getUsername());
        return true;
    }

    /**
     * 修改密码
     */
    public boolean changePassword(String username, String oldPassword, String newPassword) {
        if (username == null || oldPassword == null || newPassword == null) {
            return false;
        }

        User user = users.get(username.trim().toLowerCase());
        if (user == null) {
            return false;
        }

        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            return false;
        }

        if (newPassword.length() < 6) {
            return false;
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setPasswordChangedAt(LocalDateTime.now());
        users.put(user.getUsername(), user);
        
        log.info("修改密码: {}", user.getUsername());
        return true;
    }

    /**
     * 删除用户
     */
    public boolean deleteUser(String username, User operator) {
        if (username == null) {
            return false;
        }

        if (operator == null || !operator.getRole().isAtLeast(Role.ADMIN)) {
            log.warn("无权限删除用户: {}", operator != null ? operator.getUsername() : "null");
            return false;
        }

        String targetUsername = username.trim().toLowerCase();
        User removed = users.remove(targetUsername);
        
        if (removed != null) {
            log.info("删除用户: {}", targetUsername);
            return true;
        }
        
        return false;
    }

    /**
     * 解锁用户
     */
    public boolean unlockUser(String username) {
        if (username == null) {
            return false;
        }

        User user = users.get(username.trim().toLowerCase());
        if (user == null) {
            return false;
        }

        user.setLocked(false);
        user.setFailedLoginAttempts(0);
        users.put(user.getUsername(), user);
        
        log.info("解锁用户: {}", username);
        return true;
    }

    /**
     * 获取所有用户列表
     */
    public List<User> getAllUsers() {
        return new ArrayList<>(users.values());
    }

    /**
     * 检查用户是否有指定权限
     */
    public boolean hasPermission(User user, Permission permission) {
        if (user == null || permission == null) {
            return false;
        }
        return user.hasPermission(permission);
    }

    /**
     * 检查用户是否可以访问指定应用
     */
    public boolean canAccessApplication(User user, String application) {
        if (user == null) {
            return false;
        }
        return user.canAccessApplication(application);
    }

    /**
     * 登录结果
     */
    @lombok.Builder
    @lombok.Data
    public static class LoginResult {
        private boolean success;
        private String message;
        private String token;
        private String username;
        private String displayName;
        private String role;
        private List<Permission> permissions;
    }

    /**
     * 创建用户结果
     */
    @lombok.Builder
    @lombok.Data
    public static class CreateUserResult {
        private boolean success;
        private String message;
        private User user;
    }
}
