# SkillHub 飞书登录版 — 部署指南

> **适用版本**: 基于 SkillHub 0.1.0 定制，仅保留飞书 OAuth2 登录（GitHub/GitLab/OIDC/密码登录均已移除）
>
> **与官方版区别**: 官方版支持多种登录方式，本版本只支持飞书。镜像需从源码构建，不可从 GitHub Container Registry 直接拉取。

---

## 前置条件

| 依赖 | 版本 | 说明 |
|------|------|------|
| Docker | 20.10+ | 含 docker compose 插件 |
| Java | 21（仅构建时需要） | 构建 Docker 镜像用 |
| Node.js | 22（仅构建时需要） | 构建前端 Docker 镜像用 |
| 飞书企业应用 | — | 用于 OAuth2 登录 |
| 服务器 | Linux (amd64/arm64) | 需开放 80/443 端口 |

---

## 一、飞书开放平台配置

### 1.1 创建应用

1. 登录 [飞书开放平台](https://open.feishu.cn)
2. 创建 **企业自建应用**，名称填"SkillHub"
3. 进入应用 → **安全设置** → 添加回调域名：
   - 内网部署：`192.168.x.x`（你的服务器内网 IP）
   - 公网部署：`skillhub.your-company.com`

### 1.2 获取凭证

进入应用 → **凭证与基础信息**，记录：

| 参数 | 说明 |
|------|------|
| App ID | 形如 `cli_xxxxxxxxxxxx` |
| App Secret | 应用密钥 |

### 1.3 发布应用

1. 进入 **应用发布** → 创建版本（如 `1.0.0`）
2. 提交审核并通知管理员通过
3. 确认状态为 **"已发布"**

---

## 二、部署方案选择

推荐使用 **Docker Compose** 部署。如果服务器不支持 Docker，可使用 **裸机部署**。

| 方案 | 适用场景 | 复杂度 |
|------|---------|:---:|
| [方案 A：Docker Compose](#方案-adocker-compose-推荐) | 有 Docker 环境 | 低 |
| [方案 B：裸机部署](#方案-b裸机部署) | 无 Docker、物理机/VM | 中 |

---

## 方案 A：Docker Compose（推荐）

### A.1 构建镜像

```bash
# 方式一：从官方仓库克隆后应用飞书定制（推荐推送到你自己的 Git 仓库）
git clone https://github.com/iflytek/skillhub.git
cd skillhub

# 方式二：直接将当前已定制的项目目录打包上传到构建机器
tar -czf skillhub-feishu.tar.gz --exclude='.git' --exclude='node_modules' \
    --exclude='server/target' --exclude='web/node_modules' \
    /path/to/skillhub/
scp skillhub-feishu.tar.gz user@build-machine:/tmp/
```

### A.2 构建后端镜像

```bash
cd server
docker build -t skillhub-server:feishu -f Dockerfile .
cd ..
```

### A.3 构建前端镜像

```bash
cd web
docker build -t skillhub-web:feishu -f Dockerfile .
cd ..
```

### A.4 导出镜像（部署到其他服务器时）

```bash
# 在构建机器上导出
docker save skillhub-server:feishu skillhub-web:feishu ghcr.io/iflytek/skillhub-scanner:latest | gzip > skillhub-feishu-images.tar.gz

# 复制到目标服务器后导入
scp skillhub-feishu-images.tar.gz user@your-server:/opt/skillhub/
ssh user@your-server
cd /opt/skillhub
docker load < skillhub-feishu-images.tar.gz
```

### A.5 准备配置文件

创建 `compose.yml`：

```yaml
services:
  skill-scanner:
    image: ghcr.io/iflytek/skillhub-scanner:latest  # 扫描器未修改，直接用官方镜像
    restart: unless-stopped
    healthcheck:
      test: ["CMD", "wget", "-qO-", "http://127.0.0.1:8000/health"]
      interval: 10s
      timeout: 5s
      retries: 10

  postgres:
    image: postgres:16-alpine
    restart: unless-stopped
    ports:
      - "127.0.0.1:5432:5432"
    environment:
      POSTGRES_DB: skillhub
      POSTGRES_USER: skillhub
      POSTGRES_PASSWORD: ${DB_PASSWORD:-skillhub_demo}
    volumes:
      - postgres_data:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U skillhub -d skillhub"]
      interval: 5s
      timeout: 5s
      retries: 10

  redis:
    image: redis:7-alpine
    restart: unless-stopped
    ports:
      - "127.0.0.1:6379:6379"
    command: ["redis-server", "--appendonly", "yes"]
    volumes:
      - redis_data:/data
    healthcheck:
      test: ["CMD", "redis-cli", "ping"]
      interval: 5s
      timeout: 5s
      retries: 10

  server:
    image: skillhub-server:feishu  # 自构建的飞书版镜像
    restart: unless-stopped
    ports:
      - "127.0.0.1:8080:8080"
    environment:
      SPRING_PROFILES_ACTIVE: docker
      JAVA_TOOL_OPTIONS: "-Djava.net.preferIPv4Stack=true"
      SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/skillhub
      SPRING_DATASOURCE_USERNAME: skillhub
      SPRING_DATASOURCE_PASSWORD: ${DB_PASSWORD:-skillhub_demo}
      REDIS_HOST: redis
      REDIS_PORT: 6379
      SKILLHUB_PUBLIC_BASE_URL: ${SKILLHUB_PUBLIC_BASE_URL}
      FEISHU_APP_ID: ${FEISHU_APP_ID}
      FEISHU_APP_SECRET: ${FEISHU_APP_SECRET}
      SKILLHUB_DOWNLOAD_ANON_COOKIE_SECRET: ${SKILLHUB_DOWNLOAD_ANON_COOKIE_SECRET}
      SKILLHUB_STORAGE_PROVIDER: ${SKILLHUB_STORAGE_PROVIDER:-local}
      STORAGE_BASE_PATH: /var/lib/skillhub/storage
      SKILLHUB_SECURITY_SCANNER_ENABLED: "true"
      SKILLHUB_SECURITY_SCANNER_URL: http://skill-scanner:8000
      SKILLHUB_SECURITY_SCANNER_MODE: upload
      BOOTSTRAP_ADMIN_ENABLED: ${BOOTSTRAP_ADMIN_ENABLED:-false}
      BOOTSTRAP_ADMIN_USERNAME: ${BOOTSTRAP_ADMIN_USERNAME:-admin}
      BOOTSTRAP_ADMIN_PASSWORD: ${BOOTSTRAP_ADMIN_PASSWORD:-ChangeMe!2026}
    volumes:
      - skillhub_storage:/var/lib/skillhub/storage
    depends_on:
      postgres:
        condition: service_healthy
      redis:
        condition: service_healthy
      skill-scanner:
        condition: service_healthy
    healthcheck:
      test: ["CMD", "wget", "-qO-", "http://localhost:8080/actuator/health"]
      interval: 10s
      timeout: 5s
      retries: 30
      start_period: 180s

  web:
    image: skillhub-web:feishu  # 自构建的飞书版前端镜像
    restart: unless-stopped
    ports:
      - "80:80"
    environment:
      SKILLHUB_API_UPSTREAM: http://server:8080
      SKILLHUB_PUBLIC_BASE_URL: ${SKILLHUB_PUBLIC_BASE_URL}
    depends_on:
      server:
        condition: service_healthy
    healthcheck:
      test: ["CMD", "wget", "-qO-", "http://127.0.0.1/nginx-health"]
      interval: 10s
      timeout: 5s
      retries: 12
      start_period: 10s

volumes:
  postgres_data:
  redis_data:
  skillhub_storage:
```

### A.6 创建环境变量文件

创建 `.env`：

```bash
# ========== 必填 ==========

# 飞书应用凭证（从飞书开放平台获取）
FEISHU_APP_ID=cli_xxxxxxxxxxxx
FEISHU_APP_SECRET=xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx

# 站点访问地址（所有用户都能访问的地址，不能是 localhost）
SKILLHUB_PUBLIC_BASE_URL=http://192.168.x.x

# 匿名下载 Cookie 加密密钥（至少 32 字符，随机生成）
SKILLHUB_DOWNLOAD_ANON_COOKIE_SECRET=a1b2c3d4e5f6g7h8i9j0k1l2m3n4o5p6

# ========== 可选 ==========

# 数据库密码（生产环境务必修改）
DB_PASSWORD=skillhub_demo

# 首次部署时打开，会自动创建管理员账号 admin
BOOTSTRAP_ADMIN_ENABLED=true
BOOTSTRAP_ADMIN_USERNAME=admin
BOOTSTRAP_ADMIN_PASSWORD=ChangeMe!2026

# 存储后端: local（文件）或 s3（对象存储）
SKILLHUB_STORAGE_PROVIDER=local
```

### A.7 启动服务

```bash
# 上传文件到服务器
scp compose.yml .env user@your-server:/opt/skillhub/

# SSH 到服务器
ssh user@your-server
cd /opt/skillhub

# 启动
docker compose up -d

# 查看状态
docker compose ps

# 查看日志
docker compose logs -f server
```

### A.8 验证部署

```bash
# 检查健康状态
curl http://localhost:8080/actuator/health

# 检查飞书登录是否可用
curl http://localhost:8080/api/v1/auth/methods
# 应返回: {"data":[{"id":"oauth-feishu","methodType":"OAUTH_REDIRECT",...}]}
```

浏览器访问 `http://<服务器IP>` 或 `https://<你的域名>`，确认：
- 登录页只显示"使用飞书登录"按钮
- 点击后跳转飞书授权页
- 授权后自动回到 SkillHub 首页
- 右上角显示飞书用户名

---

## 方案 B：裸机部署

无需 Docker，直接在 Linux 服务器上部署。

### B.1 安装依赖

```bash
# Ubuntu / Debian
apt update
apt install -y openjdk-21-jre-headless postgresql-16 redis-server nginx

# RHEL / CentOS
dnf install -y java-21-openjdk postgresql16-server redis nginx

# 启动服务
systemctl enable --now postgresql redis-server
```

### B.2 配置 PostgreSQL

```bash
sudo -u postgres psql <<SQL
CREATE USER skillhub WITH PASSWORD 'your_password';
CREATE DATABASE skillhub OWNER skillhub;
GRANT ALL PRIVILEGES ON DATABASE skillhub TO skillhub;
\c skillhub
GRANT ALL ON SCHEMA public TO skillhub;
SQL
```

### B.3 构建后端

在开发机上执行：

```bash
cd server
./mvnw -pl skillhub-app package -DskipTests
# 产物: skillhub-app/target/skillhub-app-0.1.0.jar
```

传到服务器：

```bash
scp skillhub-app/target/skillhub-app-0.1.0.jar user@server:/opt/skillhub/
```

### B.4 创建后端启动脚本

在服务器上创建 `/opt/skillhub/start.sh`：

```bash
#!/bin/bash
cd /opt/skillhub

# 生成密钥（仅首次）
if [ ! -f .secret ]; then
  openssl rand -hex 32 > .secret
fi
SECRET=$(cat .secret)

java \
  -Xmx1g \
  -Djava.net.preferIPv4Stack=true \
  -Dserver.port=8080 \
  -Dspring.profiles.active=docker \
  -Dspring.datasource.url=jdbc:postgresql://localhost:5432/skillhub \
  -Dspring.datasource.username=skillhub \
  -Dspring.datasource.password=your_password \
  -Dspring.data.redis.host=localhost \
  -Dspring.session.store-type=redis \
  -DFEISHU_APP_ID=cli_xxxxxxxxxxxx \
  -DFEISHU_APP_SECRET=xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx \
  -DSKILLHUB_PUBLIC_BASE_URL=http://your-server-ip \
  -DSKILLHUB_DOWNLOAD_ANON_COOKIE_SECRET=$SECRET \
  -DSKILLHUB_STORAGE_PROVIDER=local \
  -DSTORAGE_BASE_PATH=/var/lib/skillhub/storage \
  -DSKILLHUB_SECURITY_SCANNER_ENABLED=false \
  -jar skillhub-app-0.1.0.jar
```

```bash
chmod +x /opt/skillhub/start.sh
mkdir -p /var/lib/skillhub/storage
```

### B.5 创建 systemd 服务

创建 `/etc/systemd/system/skillhub.service`：

```ini
[Unit]
Description=SkillHub Server
After=network.target postgresql.service redis-server.service
Wants=postgresql.service redis-server.service

[Service]
Type=simple
User=skillhub
WorkingDirectory=/opt/skillhub
ExecStart=/opt/skillhub/start.sh
Restart=on-failure
RestartSec=10

[Install]
WantedBy=multi-user.target
```

```bash
useradd -r -s /bin/false skillhub
chown -R skillhub:skillhub /opt/skillhub /var/lib/skillhub
systemctl daemon-reload
systemctl enable --now skillhub
```

### B.6 构建并部署前端

在开发机上执行：

```bash
cd web
pnpm install && pnpm build
# 产物: dist/ 目录
```

传到服务器：

```bash
scp -r dist/* user@server:/var/www/skillhub/
```

### B.7 配置 Nginx

创建 `/etc/nginx/sites-available/skillhub`：

```nginx
server {
    listen 80;
    server_name _;
    root /var/www/skillhub;
    index index.html;

    client_max_body_size 100M;

    location / {
        try_files $uri $uri/ /index.html;
    }

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
    }

    location /oauth2/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
    }

    location /login/oauth2/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-Proto $scheme;
    }
}
```

```bash
mkdir -p /var/www/skillhub
ln -sf /etc/nginx/sites-available/skillhub /etc/nginx/sites-enabled/
rm -f /etc/nginx/sites-enabled/default
nginx -t && systemctl reload nginx
```

### B.8 验证部署

```bash
# 后端健康检查
curl http://localhost:8080/actuator/health

# 检查飞书登录配置
curl http://localhost:8080/api/v1/auth/methods
# 应返回包含 "feishu" 的 OAuth 方法

# 访问前端
curl http://localhost/
```

浏览器打开 `http://<服务器IP>` 确认登录页正常。

---

## 三、首次管理员配置

### 3.1 创建管理员

首次部署时，设置 `BOOTSTRAP_ADMIN_ENABLED=true` 启动服务，系统会自动创建管理员：

| 字段 | 默认值 |
|------|--------|
| 用户名 | `admin` |
| 密码 | `ChangeMe!2026` |

**重要**：登录后立即修改默认密码，然后关闭引导模式（删掉 `BOOTSTRAP_ADMIN_ENABLED` 重启）。

### 3.2 给飞书用户分配管理员权限

1. 用 `admin / ChangeMe!2026` 登录
2. 进入 **管理后台** → **用户管理**
3. 搜索飞书用户的用户名（飞书姓名）
4. 点击 **编辑角色** → 勾选 **SUPER_ADMIN**
5. 之后飞书用户就拥有管理员权限了

### 3.3 关闭密码登录

确认飞书登录正常、至少一个飞书用户有管理员权限后：

```bash
# 编辑 .env，关闭引导管理员
BOOTSTRAP_ADMIN_ENABLED=false

# 重启
docker compose up -d server
```

---

## 四、升级指南

### Docker 部署升级

```bash
# 1. 拉取最新代码
git pull

# 2. 重新构建
cd server && docker build -t skillhub-server:feishu -f Dockerfile . && cd ..
cd web && docker build -t skillhub-web:feishu -f Dockerfile . && cd ..

# 3. 导出并传到服务器
docker save skillhub-server:feishu skillhub-web:feishu | gzip > update.tar.gz
scp update.tar.gz user@server:/opt/skillhub/
ssh user@server
cd /opt/skillhub
docker load < update.tar.gz

# 4. 重启
docker compose up -d
```

### 裸机部署升级

```bash
# 1. 在开发机重新构建
cd server && ./mvnw -pl skillhub-app package -DskipTests && cd ..
cd web && pnpm install && pnpm build && cd ..

# 2. 传到服务器
scp server/skillhub-app/target/skillhub-app-0.1.0.jar user@server:/opt/skillhub/
scp -r web/dist/* user@server:/var/www/skillhub/

# 3. SSH 到服务器重启
ssh user@server
systemctl restart skillhub
```

---

## 五、数据备份

### Docker 部署

```bash
docker exec skillhub-postgres-1 pg_dump -U skillhub skillhub > skillhub_backup_$(date +%Y%m%d).sql
tar -czf skillhub_data_$(date +%Y%m%d).tar.gz /var/lib/docker/volumes/skillhub_*
```

### 裸机部署

```bash
sudo -u postgres pg_dump skillhub > skillhub_backup_$(date +%Y%m%d).sql
tar -czf skillhub_storage_$(date +%Y%m%d).tar.gz /var/lib/skillhub/storage/
```

---

## 六、常见问题

### Q: 飞书登录提示"client_id 请求不合法"

检查 `FEISHU_APP_ID` 是否填写正确，是否有空格或换行符。

### Q: 飞书提示"重定向 URL 有误"

1. 确认 `SKILLHUB_PUBLIC_BASE_URL` 和实际访问地址一致
2. 在飞书开放平台安全设置中添加了对应的回调域名

### Q: 同事飞书授权后无法连接

确保 `SKILLHUB_PUBLIC_BASE_URL` 是所有用户都能访问的地址（不能是 `localhost`）。

### Q: 如何恢复密码登录

临时开启 `BOOTSTRAP_ADMIN_ENABLED=true` 重启，用初始管理员账号登录。
