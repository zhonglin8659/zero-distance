# ZeroDistance 后端公网部署说明

这套 compose 会启动三个容器：

- `db`：PostgreSQL 16，只在 Docker 内网，不暴露 5432
- `api`：FastAPI + WebSocket，单 worker
- `nginx`：公网入口，默认监听 80，代理 API 和 WebSocket

## 1. 服务器要求

Dockerfile 已改用阿里云 Debian 源和清华 PyPI 源，适合国内服务器；如果服务器在海外，可以改回官方源。

- Ubuntu 22.04 / 24.04 或同类 Linux
- Docker Engine 24+
- Docker Compose v2（`docker compose version` 能看到版本）
- 安全组/防火墙只开放：`22`（SSH）、`80`（HTTP 测试）
- **不要开放 `5432`**

## 2. 上传文件

把整个 `backend` 目录上传到服务器，例如：

```text
/opt/zerodistance/backend
```

至少包含：

```text
Dockerfile
docker-compose.yml
nginx.conf
.env.production
requirements.txt
app/
reset_admin_password.py
```

`.env.production` 必须包含：`DATABASE_URL`、`JWT_SECRET`、`DEVICE_HMAC_SECRET`、`IMAGE_ENCRYPTION_KEY`、`ADMIN_USERNAME`、`ADMIN_PASSWORD`。其中 `IMAGE_ENCRYPTION_KEY`（Fernet，32 字节 urlsafe-base64）用于图片与敏感字段加密落盘，必须固定保存、不要随意更换，否则历史图片将无法解密。生成命令：

```bash
python -c "from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())"
```

上传后建议收紧权限：`chmod 600 .env.production`。

## 3. 修改管理员密码（建议）

编辑 `.env.production`：

```text
ADMIN_PASSWORD=换成一个强密码
```

如果数据库是第一次启动，这个密码会直接用于创建管理员。

如果数据库已经初始化过，改完 `.env.production` 后执行：

```bash
docker compose exec api python reset_admin_password.py
```

## 4. 启动

```bash
cd /opt/zerodistance/backend
docker compose up -d --build
```

若需清空所有数据重新部署（会删除数据库与图片卷，谨慎）：

```bash
docker compose down -v
docker compose up -d --build
```

查看状态：

```bash
docker compose ps
docker compose logs -f api
```

本机验证：

```bash
curl http://127.0.0.1/health
```

公网验证：

```text
http://服务器公网IP/health
```

应该返回：

```json
{"status":"ok","app":"ZeroDistance",...}
```

## 5. Android 连接

当前 nginx 监听 `80`，所以 Android 构建地址是：

```text
http://服务器公网IP/
```

在本地执行：

```powershell
cd <本地仓库>\android
.\build.ps1 -ApiBaseUrl http://服务器公网IP/
```

然后安装新生成的 APK。

如果你希望用 `8010` 端口访问，把 `docker-compose.yml` 里 nginx 的端口改成：

```yaml
ports:
  - "8010:80"
```

然后 Android 地址改成：

```text
http://服务器公网IP:8010/
```

## 6. 管理员账号

默认用户名/密码：

```text
admin / admin
```

这是数据库为空（全新初始化）时的默认值，公网测试前务必修改：编辑 `.env.production` 的 `ADMIN_PASSWORD`；若数据库已初始化，改完执行：

```bash
docker compose exec api python reset_admin_password.py
```

管理员使用独立的「零距离管理」App（`com.zerodistance.admin`）登录，不再从用户端进入。

## 7. 数据说明

这套 compose 使用的是**服务器内新建的 PostgreSQL**，不会连接你本机的：

```text
<本机 PostgreSQL 地址>
```

所以本机演示数据不会自动带过去。

如果你要把本机数据迁移到服务器，先在旧库导出：

```bash
pg_dump -h <本机数据库IP> -U <用户名> -d zerodistance > zerodistance.sql
```

上传到服务器后导入：

```bash
docker compose exec -T db psql -U zerodistance -d zerodistance < zerodistance.sql
```

注意：导入前不要已经有同名数据，否则可能主键冲突。

## 8. 备份

数据库：

```bash
docker compose exec -T db pg_dump -U zerodistance -d zerodistance > backup-$(date +%F).sql
```

图片：

```bash
docker run --rm \
  -v zerodistance_uploads:/data \
  -v "$PWD":/backup \
  alpine tar czf /backup/uploads-$(date +%F).tar.gz -C /data .
```

## 9. 更新

```bash
cd /opt/zerodistance/backend
docker compose up -d --build
```

`pgdata` 和 `uploads` 是命名卷，正常重建 API 不会丢数据。

## 10. 常见问题

### 80 端口被占用 / 使用 28899

如果使用 `28899`，nginx 容器仍然监听 `80`，compose 映射应为：

```yaml
nginx:
  ports:
    - "28899:80"
```

不要写成 `28899:28899`，除非同时修改 `nginx.conf` 里的 `listen`。

然后安全组开放 `28899`，Android 地址改成：

```text
http://IP:28899/
```
### 容器启动失败

```bash
docker compose logs -f db
docker compose logs -f api
docker compose logs -f nginx
```

### 修改数据库密码

不要在数据库卷已经初始化后只改 `.env.production` 里的 `POSTGRES_PASSWORD`，否则 API 会连不上。第一次启动前改好；如果改密码，必须同时改 `DATABASE_URL` 里的密码。已经启动后要改，需要进入 PostgreSQL 执行 `ALTER USER`，或者删除 `pgdata` 卷重来（会丢数据）。

## 11. 再次提醒

当前是 **HTTP 测试部署**：

- Token、聊天内容、管理员密码都是明文
- 没有 HTTPS
- 没有限流/防爆破
- 安装包外流后，别人可以自动注册

只建议短时间公网自测。正式使用前应加域名 + HTTPS，并考虑邀请码/设备白名单。