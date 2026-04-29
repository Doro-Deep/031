# 高性能日志实时检索与分析系统 - 本地运行教程

## 目录
1. [环境准备](#1-环境准备)
2. [项目构建](#2-项目构建)
3. [启动服务](#3-启动服务)
4. [API接口使用](#4-api接口使用)
5. [测试示例](#5-测试示例)
6. [常见问题](#6-常见问题)

---

## 1. 环境准备

### 1.1 必需软件

| 软件 | 版本要求 | 说明 |
|------|----------|------|
| JDK | 11+ | Java开发环境 |
| Maven | 3.6+ | 项目构建工具 |

### 1.2 环境变量配置

确保以下环境变量已正确配置：

```bash
# Windows
JAVA_HOME=C:\Program Files\Java\jdk-11
MAVEN_HOME=C:\Program Files\Apache\maven

# Linux/Mac
export JAVA_HOME=/usr/lib/jvm/java-11-openjdk
export MAVEN_HOME=/opt/maven
```

### 1.3 验证环境

```bash
# 验证Java版本
java -version

# 验证Maven版本
mvn -version
```

---

## 2. 项目构建

### 2.1 项目结构

```
log-analysis-system/
├── pom.xml                    # Maven配置文件
├── src/
│   └── main/
│       ├── java/
│       │   └── com/logsearch/
│       │       ├── LogAnalysisApplication.java  # 启动类
│       │       ├── config/                      # 配置类
│       │       ├── controller/                  # 控制器
│       │       ├── model/                       # 数据模型
│       │       ├── ingestion/                   # 日志接入
│       │       ├── index/                       # 索引模块
│       │       ├── search/                      # 搜索模块
│       │       ├── security/                    # 安全模块
│       │       ├── analysis/                    # 分析模块
│       │       ├── export/                      # 导出模块
│       │       └── maintenance/                 # 维护模块
│       └── resources/
│           └── application.yml                  # 应用配置
└── docs/
    ├── ARCHITECTURE.md                          # 架构设计文档
    └── GETTING_STARTED.md                       # 本文档
```

### 2.2 Maven依赖说明

核心依赖包：
- **spring-boot-starter-web**: Web框架
- **spring-boot-starter-security**: 安全框架
- **spring-boot-starter-aop**: 面向切面编程
- **lucene-core**: 全文检索引擎
- **ik-analyzer**: 中文分词器
- **jjwt**: JWT认证
- **opencsv**: CSV导出
- **lombok**: 代码简化

### 2.3 构建项目

```bash
# 进入项目目录
cd d:\ai_code\031

# 清理并编译项目
mvn clean compile

# 执行测试（可选）
mvn test

# 打包项目
mvn package -DskipTests
```

打包成功后，在 `target/` 目录下会生成：
- `log-analysis-system-1.0.0.jar` - 可执行JAR包

---

## 3. 启动服务

### 3.1 配置说明

配置文件位于 `src/main/resources/application.yml`，主要配置项：

```yaml
server:
  port: 8080                    # 服务端口

# 日志队列配置
log:
  queue:
    capacity: 100000           # 队列容量
    batch-size: 1000           # 批量大小
    batch-timeout-ms: 500      # 批量超时

  # 索引配置
  index:
    directory: ./data/index    # 索引存储目录
    shard-strategy: daily      # 分片策略 (daily/hourly/monthly)
    retention-days: 30         # 数据保留天数
    max-size-gb: 100           # 最大容量(GB)

# JWT配置
jwt:
  secret: your-secret-key      # JWT密钥（生产环境请修改）
  expiration-ms: 86400000      # Token有效期(24小时)
```

### 3.2 启动方式

#### 方式一：IDE启动（开发调试）

1. 使用IDE（IntelliJ IDEA / Eclipse）打开项目
2. 找到启动类 `LogAnalysisApplication.java`
3. 右键 -> Run 'LogAnalysisApplication'

#### 方式二：Maven启动

```bash
mvn spring-boot:run
```

#### 方式三：JAR包启动

```bash
# 使用默认配置
java -jar target/log-analysis-system-1.0.0.jar

# 指定配置文件
java -jar target/log-analysis-system-1.0.0.jar --spring.config.location=./application.yml

# 后台运行（Linux/Mac）
nohup java -jar target/log-analysis-system-1.0.0.jar > app.log 2>&1 &

# 后台运行（Windows）
start javaw -jar target/log-analysis-system-1.0.0.jar
```

### 3.3 启动验证

启动成功后，控制台会输出：

```
================================================
  高性能日志实时检索与分析系统
  High-Performance Log Analysis System
================================================

  .   ____          _            __ _ _
 /\\ / ___'_ __ _ _(_)_ __  __ _ \ \ \ \
( ( )\___ | '_ | '_| | '_ \/ _` | \ \ \ \
 \\/  ___)| |_)| | | | | || (_| |  ) ) ) )
  '  |____| .__|_| |_|_| |_\__, | / / / /
 =========|_|==============|___/=/_/_/_/
 :: Spring Boot ::                (v2.7.18)

... 中间日志 ...

================================================
  系统启动成功！
  访问地址: http://localhost:8080
================================================
```

### 3.4 健康检查

访问健康检查接口验证服务状态：

```bash
# Windows
curl http://localhost:8080/api/auth/login -X POST -H "Content-Type: application/json" -d "{\"username\":\"admin\",\"password\":\"admin123\"}"

# 或使用浏览器访问
# http://localhost:8080
```

---

## 4. API接口使用

### 4.1 默认账号

系统初始化时会创建3个默认用户：

| 用户名 | 密码 | 角色 | 权限说明 |
|--------|------|------|----------|
| admin | admin123 | ADMIN | 管理员，所有权限 |
| operator | operator123 | OPERATOR | 操作员，日志操作权限 |
| guest | guest123 | GUEST | 访客，只读权限 |

### 4.2 认证接口

#### 4.2.1 用户登录

```bash
# 请求
POST http://localhost:8080/api/auth/login
Content-Type: application/json

{
    "username": "admin",
    "password": "admin123"
}

# 响应
{
    "success": true,
    "code": 200,
    "message": "操作成功",
    "data": {
        "success": true,
        "message": "登录成功",
        "token": "eyJhbGciOiJIUzI1NiJ9...",
        "username": "admin",
        "displayName": "系统管理员",
        "role": "ADMIN",
        "permissions": [...]
    }
}
```

#### 4.2.2 获取当前用户信息

```bash
# 请求
GET http://localhost:8080/api/auth/me
Authorization: Bearer <your-token>

# 响应
{
    "success": true,
    "code": 200,
    "data": {
        "id": "...",
        "username": "admin",
        "displayName": "系统管理员",
        "role": "ADMIN",
        "roleLevel": 3,
        "permissions": [...]
    }
}
```

#### 4.2.3 刷新Token

```bash
# 请求
POST http://localhost:8080/api/auth/refresh
Authorization: Bearer <your-token>

# 响应
{
    "success": true,
    "data": "new-jwt-token"
}
```

### 4.3 日志接入接口

#### 4.3.1 单条日志接入

```bash
# 请求
POST http://localhost:8080/api/logs/ingest
Authorization: Bearer <your-token>
Content-Type: application/json

{
    "structured": false,
    "message": "[2024-01-15 10:30:45.123] [INFO] [main] [com.example.MyService] - 用户登录成功: user001",
    "application": "user-service",
    "module": "auth"
}

# 响应
{
    "success": true,
    "message": "日志接收成功"
}
```

#### 4.3.2 结构化日志接入

```bash
# 请求
POST http://localhost:8080/api/logs/ingest
Authorization: Bearer <your-token>
Content-Type: application/json

{
    "structured": true,
    "timestamp": "2024-01-15T10:30:45",
    "level": "ERROR",
    "application": "order-service",
    "module": "payment",
    "threadName": "http-nio-8080-exec-3",
    "className": "com.example.PaymentService",
    "methodName": "processPayment",
    "lineNumber": 156,
    "message": "支付处理失败，订单号: ORDER-20240115-001",
    "exceptionType": "java.sql.SQLTimeoutException",
    "exceptionMessage": "数据库连接超时",
    "exceptionStack": "java.sql.SQLTimeoutException: Connection timeout\n\tat com.mysql.cj...",
    "sourceHost": "192.168.1.100",
    "traceId": "abc123-def456-ghi789",
    "spanId": "span-001"
}
```

#### 4.3.3 批量日志接入

```bash
# 请求
POST http://localhost:8080/api/logs/ingest/batch
Authorization: Bearer <your-token>
Content-Type: application/json

{
    "structured": false,
    "logs": [
        "[2024-01-15 10:30:45] [INFO] [main] Application started",
        "[2024-01-15 10:30:46] [DEBUG] [pool-1] Loading configuration",
        "[2024-01-15 10:30:47] [INFO] [main] Ready to serve requests"
    ],
    "application": "test-app"
}

# 响应
{
    "success": true,
    "data": 3,
    "message": "批量接收完成，共 3 条"
}
```

### 4.4 日志搜索接口

#### 4.4.1 关键词搜索

```bash
# 请求
POST http://localhost:8080/api/logs/search
Authorization: Bearer <your-token>
Content-Type: application/json

{
    "keyword": "登录失败",
    "page": 0,
    "pageSize": 20,
    "highlight": true
}

# 响应
{
    "success": true,
    "data": {
        "success": true,
        "logs": [
            {
                "id": "uuid-001",
                "timestamp": "2024-01-15T10:30:45",
                "level": "WARN",
                "message": "用户登录失败: admin (密码错误)",
                ...
            }
        ],
        "totalHits": 156,
        "page": 0,
        "pageSize": 20,
        "totalPages": 8,
        "queryTimeMs": 25,
        "highlights": {
            "uuid-001": {
                "message": ["用户<em>登录失败</em>: admin (密码错误)"]
            }
        }
    }
}
```

#### 4.4.2 多条件组合搜索

```bash
# 请求
POST http://localhost:8080/api/logs/search
Authorization: Bearer <your-token>
Content-Type: application/json

{
    "keyword": "异常 error",
    "levels": ["ERROR", "FATAL", "WARN"],
    "applications": ["user-service", "order-service"],
    "startTime": "2024-01-14T00:00:00",
    "endTime": "2024-01-15T23:59:59",
    "exceptionOnly": true,
    "page": 0,
    "pageSize": 100,
    "sortField": "timestamp",
    "sortDesc": true
}
```

#### 4.4.3 根据TraceID查询

```bash
# 请求
GET http://localhost:8080/api/logs/trace/{traceId}?limit=100
Authorization: Bearer <your-token>

# 示例
GET http://localhost:8080/api/logs/trace/abc123-def456?limit=50
```

#### 4.4.4 根据ID查询详情

```bash
# 请求
GET http://localhost:8080/api/logs/{logId}
Authorization: Bearer <your-token>
```

### 4.5 日志导出接口

#### 4.5.1 创建异步导出任务

```bash
# 请求
POST http://localhost:8080/api/export/task
Authorization: Bearer <your-token>
Content-Type: application/json

{
    "format": "CSV",
    "searchRequest": {
        "levels": ["ERROR"],
        "startTime": "2024-01-14T00:00:00",
        "endTime": "2024-01-15T23:59:59",
        "pageSize": 10000
    }
}

# 响应
{
    "success": true,
    "data": "task-uuid-001",
    "message": "导出任务已创建，任务ID: task-uuid-001"
}
```

#### 4.5.2 查询导出任务状态

```bash
# 请求
GET http://localhost:8080/api/export/task/{taskId}
Authorization: Bearer <your-token>

# 响应
{
    "success": true,
    "data": {
        "id": "task-uuid-001",
        "status": "COMPLETED",
        "format": "CSV",
        "totalRecords": 1523,
        "processedRecords": 1523,
        "fileName": "export_task-uuid_20240115_103045.csv",
        "message": "导出成功"
    }
}
```

#### 4.5.3 下载导出文件

```bash
# 请求
GET http://localhost:8080/api/export/download/{taskId}
Authorization: Bearer <your-token>

# 响应: 文件下载
Content-Type: application/octet-stream
Content-Disposition: attachment; filename="export_xxx.csv"
```

#### 4.5.4 同步导出（小数据量）

```bash
# 请求
POST http://localhost:8080/api/export/sync
Authorization: Bearer <your-token>
Content-Type: application/json

{
    "format": "JSON",
    "logs": [
        { ... },
        { ... }
    ]
}

# 响应
{
    "success": true,
    "data": {
        "success": true,
        "recordCount": 10,
        "filePath": "./data/exports/export_20240115_103045.json"
    }
}
```

### 4.6 索引维护接口

#### 4.6.1 获取索引状态

```bash
# 请求
GET http://localhost:8080/api/maintenance/status
Authorization: Bearer <your-token>

# 响应
{
    "success": true,
    "data": {
        "retentionDays": 30,
        "maxSizeGB": 100.0,
        "totalIndexSizeGB": 0.5,
        "shardCount": 3,
        "optimizationHistoryCount": 0,
        "cleanupHistoryCount": 0
    }
}
```

#### 4.6.2 获取索引统计

```bash
# 请求
GET http://localhost:8080/api/maintenance/index-stats
Authorization: Bearer <your-token>

# 响应
{
    "success": true,
    "data": {
        "totalDocuments": 15234,
        "totalShards": 3,
        "indexDirectory": "./data/index",
        "shardStrategy": "daily"
    }
}
```

#### 4.6.3 执行手动维护

```bash
# 请求
POST http://localhost:8080/api/maintenance/run
Authorization: Bearer <your-token>

# 响应
{
    "success": true,
    "data": {
        "optimizationCount": 2,
        "expiredRemoved": 0,
        "oversizedRemoved": 0,
        "totalIndexSizeGB": 0.5
    },
    "message": "维护任务执行完成"
}
```

#### 4.6.4 执行索引优化

```bash
# 请求
POST http://localhost:8080/api/maintenance/optimize
Authorization: Bearer <your-token>
```

#### 4.6.5 提交索引更改

```bash
# 请求
POST http://localhost:8080/api/maintenance/commit
Authorization: Bearer <your-token>
```

### 4.7 用户管理接口（管理员权限）

#### 4.7.1 获取所有用户

```bash
# 请求
GET http://localhost:8080/api/auth/users
Authorization: Bearer <admin-token>
```

#### 4.7.2 创建新用户

```bash
# 请求
POST http://localhost:8080/api/auth/users
Authorization: Bearer <admin-token>
Content-Type: application/json

{
    "username": "newuser",
    "password": "password123",
    "displayName": "新用户",
    "email": "user@example.com",
    "role": "OPERATOR"
}
```

#### 4.7.3 删除用户

```bash
# 请求
DELETE http://localhost:8080/api/auth/users/{username}
Authorization: Bearer <admin-token>
```

#### 4.7.4 解锁用户

```bash
# 请求
POST http://localhost:8080/api/auth/users/{username}/unlock
Authorization: Bearer <admin-token>
```

---

## 5. 测试示例

### 5.1 完整测试流程

#### 步骤1：获取Token

```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123"}'
```

记录返回的token，后续请求使用。

#### 步骤2：接入测试日志

```bash
# Windows (PowerShell)
$token = "your-token-here"
$headers = @{
    "Authorization" = "Bearer $token"
    "Content-Type" = "application/json"
}

# 单条日志
$body1 = @{
    structured = $false
    message = "[2024-01-15 10:30:45] [INFO] [main] [com.example.TestService] - 测试日志消息 - 用户查询成功"
    application = "test-app"
} | ConvertTo-Json

Invoke-RestMethod -Uri "http://localhost:8080/api/logs/ingest" -Method POST -Headers $headers -Body $body1

# 异常日志
$body2 = @{
    structured = $true
    level = "ERROR"
    message = "处理订单时发生异常"
    application = "test-app"
    exceptionType = "java.lang.NullPointerException"
    exceptionMessage = "订单对象为空"
} | ConvertTo-Json

Invoke-RestMethod -Uri "http://localhost:8080/api/logs/ingest" -Method POST -Headers $headers -Body $body2
```

#### 步骤3：搜索测试

```bash
# 等待索引提交（约10秒），或手动提交
Invoke-RestMethod -Uri "http://localhost:8080/api/maintenance/commit" -Method POST -Headers $headers

# 搜索"测试"关键词
$searchBody = @{
    keyword = "测试"
    page = 0
    pageSize = 10
} | ConvertTo-Json

Invoke-RestMethod -Uri "http://localhost:8080/api/logs/search" -Method POST -Headers $headers -Body $searchBody

# 搜索异常日志
$searchBody2 = @{
    exceptionOnly = $true
    levels = @("ERROR", "FATAL")
} | ConvertTo-Json

Invoke-RestMethod -Uri "http://localhost:8080/api/logs/search" -Method POST -Headers $headers -Body $searchBody2
```

#### 步骤4：导出测试

```bash
# 创建导出任务
$exportBody = @{
    format = "CSV"
    searchRequest = @{
        levels = @("ERROR")
    }
} | ConvertTo-Json -Depth 3

$taskResult = Invoke-RestMethod -Uri "http://localhost:8080/api/export/task" -Method POST -Headers $headers -Body $exportBody
$taskId = $taskResult.data

# 等待任务完成，查询状态
Start-Sleep -Seconds 2
Invoke-RestMethod -Uri "http://localhost:8080/api/export/task/$taskId" -Headers $headers
```

### 5.2 使用Postman测试

1. 打开Postman
2. 导入以下接口集合：

```
基础URL: http://localhost:8080

认证相关:
POST /api/auth/login          - 登录获取Token
GET  /api/auth/me             - 获取当前用户

日志相关:
POST /api/logs/ingest         - 接入单条日志
POST /api/logs/ingest/batch   - 批量接入日志
POST /api/logs/search         - 搜索日志
GET  /api/logs/{id}            - 按ID查询
GET  /api/logs/trace/{traceId} - 按TraceID查询

导出相关:
POST /api/export/task         - 创建导出任务
GET  /api/export/task/{id}     - 查询任务状态
GET  /api/export/download/{id} - 下载文件

维护相关:
GET  /api/maintenance/status   - 获取状态
POST /api/maintenance/commit   - 提交索引
POST /api/maintenance/run      - 执行维护
```

3. 在Postman中设置环境变量：
   - `baseUrl`: `http://localhost:8080`
   - `token`: 登录后获取的JWT Token

4. 在请求头中添加：
   - `Authorization`: `Bearer {{token}}`

---

## 6. 常见问题

### 6.1 启动问题

**Q: 启动时提示端口被占用？**

A: 修改 `application.yml` 中的端口配置：
```yaml
server:
  port: 8081  # 改为其他端口
```

**Q: 提示无法连接到索引目录？**

A: 确保应用有目录读写权限，或修改索引目录：
```yaml
log:
  index:
    directory: /tmp/log-index  # 使用绝对路径
```

**Q: Lombok注解不生效？**

A: 确保IDE安装了Lombok插件，且已启用注解处理。

### 6.2 搜索问题

**Q: 刚接入的日志搜索不到？**

A: 索引提交有延迟（默认10秒），可手动提交：
```bash
POST /api/maintenance/commit
```

**Q: 中文搜索不准确？**

A: 确保使用了正确的中文分词器，检查日志格式是否支持解析。

**Q: 搜索结果为空？**

检查以下几点：
1. 确认日志已接入且索引已提交
2. 确认搜索条件正确
3. 检查时间范围是否包含日志时间

### 6.3 权限问题

**Q: 登录失败？**

A: 确认使用了正确的默认账号：
- admin / admin123
- operator / operator123
- guest / guest123

**Q: 提示"无权限访问"？**

A: 检查用户角色是否有对应权限：
| 操作 | 所需角色 |
|------|----------|
| 查看/搜索日志 | GUEST+ |
| 导出/删除日志 | OPERATOR+ |
| 索引维护 | OPERATOR+ |
| 用户管理 | ADMIN |

### 6.4 性能问题

**Q: 日志接入变慢？**

A: 检查队列状态：
```bash
GET /api/logs/ingestion-status
```

如果队列积压过大，可以：
1. 增加处理线程数
2. 增加批量大小
3. 检查索引写入性能

**Q: 搜索变慢？**

A: 执行索引优化：
```bash
POST /api/maintenance/optimize
```

或检查索引分片数量，考虑调整分片策略。

### 6.5 存储问题

**Q: 磁盘空间不足？**

A: 1. 检查索引大小：
```bash
GET /api/maintenance/status
```

2. 调整保留策略：
```yaml
log:
  index:
    retention-days: 15  # 减少保留天数
    max-size-gb: 50     # 减小最大容量
```

3. 手动清理：
```bash
POST /api/maintenance/run
```

---

## 7. 进阶配置

### 7.1 生产环境建议

1. **修改JWT密钥**
```yaml
jwt:
  secret: your-very-long-and-secure-secret-key-at-least-256-bits
```

2. **调整日志级别**
```yaml
logging:
  level:
    com.logsearch: INFO  # 生产环境使用INFO
```

3. **启用HTTPS**
```yaml
server:
  ssl:
    enabled: true
    key-store: classpath:keystore.p12
    key-store-password: your-password
    key-store-type: PKCS12
```

### 7.2 监控配置

建议监控以下指标：
- 队列积压量 (`logQueue.size()`)
- 索引总大小
- 查询平均耗时
- 错误日志比例

---

## 8. 联系与支持

如有问题，请检查：
1. 日志文件 (`logs/app.log`)
2. 控制台输出
3. 本文档的常见问题部分

---

*文档版本: 1.0.0*
*最后更新: 2026-04-29*
