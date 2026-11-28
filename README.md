# ZeroDistance（零距离）

私有 Android 即时通讯（IM）应用，包含后端与 Android 双客户端（用户端 + 管理端）。

## 功能概览

- 账号：手机注册（昵称 / 账号 / 密码 / 身份）+ 登录；忘记密码只能重新注册（服务端聊天记录保留）。
- 角色：普通用户、平台用户、超级管理员。
  - 普通用户：私聊、群聊（默认群 + 被拉入的群）、文字、图片；不能建群/拉人。
  - 平台用户：注册后需管理员审核；维护个人资料并展示在普通用户「同城」；只能回复（被普通用户先发起后）私聊，不能主动首次私聊、不能建群。
  - 超级管理员：影子账号，对普通/平台用户不可见；可查看/删除任意会话与消息、封禁账号、建群/解散群、以「平台客服」身份发消息、发布平台公告、终止平台服务。
- 用户端底部 4 个板块：聊天 / 群聊 / 同城 / 我（平台用户隐藏「同城」）。
- 管理端 4 个板块：聊天 / 群聊 / 用户 / 我（含平台用户审核、平台公告、平台服务终止）。
- 图片：发送前压缩（最长边 1600px，JPEG），原图上限 10MB；全屏预览支持双指缩放/双击放大。
- 消息：文字/图片发送进度、软删除（文字与图片均可删）。
- 聊天界面参考微信：不在每条气泡上显示时间，仅在消息间隔≥5 分钟时显示居中的时间分隔条。
- 平台公告：普通用户 / 平台用户两路频道，各仅一条发布中，用户端顶部跑马灯展示。
- 平台服务终止：二次确认 + 管理员密码，封禁除管理员外全部用户并强制下线、禁止登录（可恢复）。

## 目录结构

```
backend/    FastAPI + PostgreSQL + WebSocket 后端
android/    Kotlin + XML/Material 客户端（多模块）
  core/     共享：网络 / 模型 / WebSocket / 工具 / 资源
  app/      用户端  com.zerodistance.app
  admin/    管理端  com.zerodistance.admin
docs/
  brand/        logo 资源（蓝白主色）
  screenshots/  模拟器验证截图
```

## 快速开始

### 后端

```powershell
cd backend
python -m pip install -r requirements.txt
Copy-Item .env.example .env   # 按需修改 DATABASE_URL 与各密钥
.\run.ps1                     # 监听 0.0.0.0:8010
```

接口文档：http://127.0.0.1:8010/docs ；健康检查：/health、/health/db。

必需环境变量（缺一不可）：`DATABASE_URL`、`JWT_SECRET`、`DEVICE_HMAC_SECRET`、`IMAGE_ENCRYPTION_KEY`。
`.env.example` 为模板；`IMAGE_ENCRYPTION_KEY`（Fernet）一旦更换，历史加密图片将无法解密，请固定保存。

公网 Docker 部署见 `backend/DEPLOY.md`。

### Android

```powershell
cd android
.\build.ps1
adb install -r ZeroDistance-user.apk
adb install -r ZeroDistance-admin.apk
```

- 用户端：注册 / 登录后进入（普通用户或平台用户）。
- 管理端：独立登录，默认 `admin / admin`（全新部署时；上线请修改 `ADMIN_PASSWORD`）。
- 默认服务地址在 `android/gradle.properties` 的 `ZD_API_BASE_URL`，可用 `.\build.ps1 -ApiBaseUrl http://<ip>:<port>/` 覆盖。

## 安全说明

- 图片与身份证等敏感字段在服务端以 Fernet（AES）加密落盘；图片读取需登录鉴权（不再公开静态目录）。
- App 端 token 使用 EncryptedSharedPreferences 存储；关闭 Coil 磁盘缓存，避免图片明文缓存。
- 聊天文字目前仍以明文存于数据库（密码为 PBKDF2 哈希）；如需应用层加密将牺牲关键词搜索能力。
- 生产环境务必使用 HTTPS。

## 截图

见 `docs/screenshots/`（截图可能滞后于最新 UI）。

## 已知限制

- 无离线推送，App 打开时拉取消息。
- 后端单 Uvicorn worker（WebSocket 连接表在内存），多实例需换 Redis pub/sub。
- 图片存后端磁盘（加密），备份需同时备份 PostgreSQL 与 uploads。
