# ZeroDistance 后端

轻量 IM 后端：FastAPI + PostgreSQL + WebSocket，面向前端 Android 双 App。公网 Docker 部署见 `DEPLOY.md`。

## 技术栈

- Python 3.11 / FastAPI / SQLAlchemy(async) / asyncpg
- PostgreSQL 16
- WebSocket（单进程内存连接表，请只跑 1 个 worker）
- 图片与敏感字段应用层加密：Fernet（AES-CBC + HMAC）

## 环境变量（必需）

在 `backend/.env`（本地）或 `backend/.env.production`（Docker）中配置，缺一不可：

- `DATABASE_URL`：`postgresql+asyncpg://user:pass@host:5432/zerodistance`
- `JWT_SECRET`：JWT 签名密钥
- `DEVICE_HMAC_SECRET`：设备指纹 HMAC 密钥
- `IMAGE_ENCRYPTION_KEY`：Fernet 密钥，用于图片/身份证加密落盘；必须固定保存，更换将导致历史图片无法解密
- 可选：`ADMIN_USERNAME` / `ADMIN_PASSWORD`（默认 `admin` / `admin`）、`MAX_IMAGE_MB`（默认 10）

生成 Fernet 密钥：

```bash
python -c "from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())"
```

可复制 `.env.example` / `.env.production.example` 作为模板。

## 启动

```powershell
cd backend
python -m pip install -r requirements.txt
.\run.ps1     # uvicorn 0.0.0.0:8010
```

- 接口文档：http://127.0.0.1:8010/docs
- 健康检查：GET /health、GET /health/db
- 启动时自动建表，并创建默认群聊与超级管理员（若不存在）

## 账号与角色

- 注册：`POST /api/v1/auth/register`（昵称 / 账号 / 密码 / 身份 normal|platform；平台用户需性别、年龄 18~35、身份证正反面，注册后 review_status=pending 等管理员审核）。
- 登录：`POST /api/v1/auth/login`（账号 + 密码 + 设备信息）；平台用户须审核通过才能登录。
- 角色：`normal` 普通用户、`platform` 平台用户、`super_admin` 超级管理员（影子账号 is_shadow=true，对普通/平台用户不可见）。
- 管理员登录：`POST /api/v1/auth/admin/login`（默认 admin/admin，token 24h）。

## 主要接口

用户/资料（`/api/v1/users`）：

- GET/PATCH `/me`、POST `/me/password`
- GET `/city`（同城：普通用户可见的已审核平台用户，支持关键字/性别/年龄筛选）
- GET `/directory`（普通用户搜索用户）、GET `/{id}`

会话与消息（`/api/v1/conversations`、`/api/v1/sync`）：

- GET `/conversations`、POST `/conversations/dm`
- GET `/conversations/{id}/messages`、POST `/conversations/{id}/messages`
- POST `/conversations/{id}/read`、DELETE `/conversations/{id}`
- GET `/api/v1/sync?after_id=&deleted_after=`

上传与图片（`/api/v1/uploads`、`/uploads`）：

- POST `/api/v1/uploads/image`、`/api/v1/uploads/register-image`（服务端压缩后加密落盘）
- GET `/uploads/{path}`（需登录鉴权，解密后返回图片；不再公开静态目录）

公告（`/api/v1/announcements`）：

- GET `/announcements/active`
- 管理员：GET/POST `/admin/announcements`、POST `/admin/announcements/{id}/publish`、`/stop`

管理端（`/api/v1/admin`，均需超级管理员）：

- 用户：GET `/users`、GET `/users/{id}`、POST `/users/{id}/ban|unban|role|approve|reject`
- 群聊：GET/POST `/groups`、DELETE `/groups/{id}`（解散，默认群不可解散）、POST `/conversations/{id}/members`、DELETE `/conversations/{id}/members/{uid}`
- 消息：GET `/conversations/{id}/messages`、GET `/messages`、DELETE `/messages/{id}`、POST `/users/{id}/message`（以“平台客服”身份发送）
- 私聊记录：GET `/dm-conversations`（查看用户之间的私聊）
- 服务：GET `/service/status`、POST `/service/terminate`、POST `/service/restore`（二次确认 + 管理员密码；终止=封禁除管理员外所有用户并强制下线、禁止登录）
- 审计：GET `/audit-logs`

## WebSocket

`ws://host:port/api/v1/ws?token=<access_token>`，事件：`message.new`、`message.deleted`、`conversation.changed`、`role.changed`、`user.banned`、`service.terminated`。发送消息走 HTTP。

## 关键规则

- 普通用户：私聊、群聊、文字、图片；不能建群/拉人。
- 平台用户：注册需审核；只能回复（须普通用户先发起）；不能主动首次私聊、不能搜索用户、不能自行建群。
- 超级管理员：影子账号；可看/删任意消息、封禁、建群/解散群、发公告、终止服务；发消息显示为“平台客服”。
- 消息软删除（文字与图片均可删），在线收 `message.deleted`，离线通过 `/sync` 补齐。

## 安全

- 图片/身份证 Fernet 加密落盘；图片读取需登录鉴权。
- 聊天文字目前明文入库（密码为 PBKDF2 哈希）；如需应用层加密会牺牲关键词搜索。
- 生产必须 HTTPS。

## 测试

```powershell
# 先启动后端，再运行
python tests\smoke_test.py
```
