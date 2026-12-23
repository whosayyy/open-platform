# 新项目开发提示词：学习成长平台（Spring Boot + React）

> 本文用于新开一个独立项目（建议新建仓库，不要放进 `open-platform` 仓库）。  
> 上半部分是需求理解与默认决策，下半部分包含一份可直接复制的主提示词，以及按阶段追加的提示词。  
> 默认技术栈与业务规则都可以改；请先看「需求理解与待确认」中的假设。

---

## 一、需求理解与默认决策

### 1. 产品定位

一个面向课程学习的成长型平台：学生在组织内选课、学习、每日打卡、获得积分和段位；教师管理课程；组织管理员管理本组织成员和课程；平台开发者查看操作日志、链路和积分审计，并运营整个平台。产品重点是**学习行为 → 每日结算 → 积分账本 → 排名/段位 → 连续学习奖励**的闭环，以及后台的可追溯性。

### 2. 角色与权限

| 角色 | 范围 | 主要能力 |
| --- | --- | --- |
| 游客 | 无 | 查看登录/注册页、公开说明 |
| 学生 `STUDENT` | 所属组织 | C 端课程、学习、打卡、积分、排名、个人主页、消息、隐私设置 |
| 教师 `TEACHER` | 所属组织 | 管理自己创建的课程与章节/课时；查看自己课程的学习情况 |
| 组织管理员 `ORG_ADMIN` | 所属组织 | 管理本组织成员、角色、课程、学习数据和本组织审计 |
| 平台管理员/开发者 `PLATFORM_ADMIN` | 全平台 | 组织管理、平台用户/角色、积分调整、结算/排行重建、操作日志、全链路追踪、规则配置 |

### 3. 关系模型（按当前理解）

- **一个组织有多个教师、学生、课程**（Organization 1:N membership / course）。
- **一个教师拥有多门课程**（Teacher 1:N Course）；课程归属唯一的组织和唯一的负责教师。
- **一个课程有多个章节、多个课时**（Course 1:N Chapter 1:N Lesson）。
- **学生与课程**：通过选课/报名表实现 **N:M**（一个学生可以学习多门课程，一门课程有多个学生）。这是对“学生与课程关系”的必要细化。
- **用户与组织**：一个用户可以属于多个组织，在不同组织里有不同角色；因此支持顶部的「切换组织」，切换后所有组织内数据（课程、排名、成员）变化。读取组织上下文使用 `X-Org-Id` 请求头，服务端验证成员关系。
- 如果实际需求是“一个学生只能属于一个组织 / 只能学一门课程”，应删掉多组织成员和 N:M 选课的设计；但当前“切换组织”的需求按多组织成员实现更合理。

### 4. 本次开发不做的内容

- 不做 AI/LLM/Agent 调用，不接 `open-platform` 运行时；本期先用 Java 21 建好业务平台，后续 Agent 能力只通过 `com.yin:open-platform` 的 BOM/Starter 接入，业务代码不直接依赖模型厂商 SDK。
- 不做小程序/App 原生端；但认证、接口和消息同步要为它们预留。
- 不做支付/订单/会员、评论/帖子、直播/视频、对象存储/向量库/Elasticsearch。
- 不做完整的微服务拆分；默认是一个模块化单体 Spring Boot 应用 + 一个 React 应用。

### 5. 默认业务规则（建议采用，均可配置）

- **有效学习日**：当天至少完成一个课时（首次完成），且课时属于已发布课程、用户已报名。
- **打卡**：每个用户每天一条 `daily_checkin`；可手动打卡，但必须在当天有有效学习；未手动打卡但完成学习的用户，在结算时自动补记，保证不丢奖励。
- **每日结算**：Asia/Shanghai 的次日 00:10 结算前一天；结算幂等，按规则版本生成不可变积分账本。
- **每日积分**：课时积分（`lesson.reward_points`，默认 10 分/首次完成；每日课时积分上限 50）+ 有效日基础 5 分 + 连续学习奖励 + 里程碑奖励。
- **连续学习**：连续有效学习日 `streak`：第 1–2 天 +0/天，3–6 天 +2/天，7–13 天 +5/天，14–29 天 +8/天，30 天及以上 +10/天；在 3/7/14/30/60/100 天当天额外奖励 10/30/60/150/300/500 分。断签后从 1 重新开始，不做补签卡（后续可加）。
- **积分归属**：课时积分归到该课时所属课程/组织；每日基础分、连续奖励和里程碑奖励归到当天“第一个完成课时”的课程/组织（即当天的主课程/主组织）。
- **排名**：首期全部为累计总榜；课程榜 = 该课程结算积分；组织榜 = 该组织结算积分；全部榜 = 所有结算积分。榜单只读取最近一次结算后的汇总数据，不计算当天未结算的临时积分。
- **段位**：默认按**全部榜（全局）当前排名**的百分位计算：前 1% 钻石、1–5% 铂金、5–20% 黄金、20–50% 白银、其余青铜；阈值存表、可调整。关闭排行榜展示的用户不出现在公开榜单中。
- **排名并列**：同名次并列（competition ranking，`1,2,2,4`）；同分时展示顺序按有效学习天数降序、用户 ID 升序，保证稳定。
- **可见性**：默认展示排行榜；用户可在隐私设置中关闭。关闭后不参与公开榜单、不显示段位；自己的排行榜接口返回“未上榜/已隐藏”。
- **短信用阿里云**：开发/测试使用 Mock，生产使用阿里云短信；验证码 6 位、5 分钟有效、单次使用、发送频率和每日频率限制、最多验证次数限制。
- **重要操作二次确认**：不只是前端弹窗；服务端签发一次性确认 Token，绑定用户、动作、资源与请求内容摘要，消费后失效。
- **消息**：本期实现站内消息收件箱与 REST 增量同步；消息由积分结算、段位变化、连续奖励等事件产生。实时 WebSocket/SSE 可作为可选增强，但不能代替消息持久化和游标同步。

### 6. 开始编码前建议确认

1. 组织与课程关系是否符合第 3 节？尤其是“学生 N:M 课程、用户可属于多个组织”。
2. 排行榜是否先只做**累计总榜**，还是需要周榜/月榜/赛季？默认先做总榜，表结构预留 `period_type`。
3. 段位按**全局排名百分位**是否合适？要不要课程/组织各自段位？
4. 积分和连续奖励的默认数值是否采用第 5 节，还是你有既定的运营规则？
5. 点赞/收藏首期是否只针对**课程**？（默认是；预留通用 `target_type`。）
6. 短信登录是否允许“未注册手机号验证后自动注册”？默认允许，并记录协议同意。
7. 前端是否接受**一个 React 应用 + `/admin` 后台布局**，而不是两个独立前端仓库？默认是。
8. 新项目的正式名称和 Java 包名是什么？默认使用 `learning-platform` / `com.yin.learning`，可全局替换。

---

## 二、主提示词（可直接复制给 AI 编程助手）

> 将下面横线之间的内容整体复制给 AI。建议在空仓库根目录使用；如果使用 Cursor / Claude Code / Codex / DeepSeek 等支持多文件编辑的工具，直接粘贴即可。

---

你是一名资深全栈架构师和编程智能体，请在当前空仓库中从零交付一个可运行、可测试、可继续迭代的学习成长平台。请直接创建和修改文件、运行构建与测试，不要只给方案或伪代码。遇到本文未覆盖但不影响主流程的细节，按合理工程惯例决策并写入 README；若与核心业务规则冲突，先列明并采用本文默认值。

## 0. 项目基本信息

- 项目代号：`learning-platform`（如我另行指定，请全局替换）。
- 后端基础包：`com.yin.learning`；数据库名：`learning_platform`。
- 交付形态：同仓库下 `backend/`（Spring Boot）+ `frontend/`（React）+ 根目录 `docker-compose.yml`、`.env.example`、`README.md`、`docs/`。
- 本期只实现业务平台：不接 LLM / Agent；不引入 `open-platform` 运行时、Spring AI、OpenAI/DeepSeek SDK，不引入 Elasticsearch、MinIO、向量数据库。后续 Agent 能力必须通过 `com.yin:open-platform` 系列 Maven 坐标接入，因此代码必须保持领域服务与外部集成解耦。

## 1. 强制技术栈与运行约束

### 后端

- Java 21（不得使用 preview API，不得添加 `--enable-preview`）。
- Spring Boot 3.5.x，Maven。
- Spring Security 6 + JWT：`jjwt` 0.12.x；密码用 BCrypt 哈希。
- MySQL 8.0（InnoDB、utf8mb4）；Flyway 管理全部 DDL 与种子数据；不得使用 Hibernate 自动建表（dDL-auto=none）。
- ORM 使用 MyBatis-Plus（选择与 Spring Boot 3.5 兼容的 3.5.x 版本）；复杂查询、排名和账本使用显式 SQL/XML。
- Redis 使用 Spring Data Redis（Lettuce）；用于验证码、刷新令牌/会话、限流、热点缓存、热点搜索词和分布式锁。
- 使用 Bean Validation、统一异常处理、MapStruct（或手写显式转换）、Lombok；Springdoc OpenAPI 输出接口文档。
- 所有外部服务（MySQL、Redis、阿里云短信）的配置通过 `application-*.yml` + 环境变量/Secret 注入，不得写死密钥。
- 统一时间：数据库存 UTC；业务日期 `study_date` 按 Asia/Shanghai 计算并以 `DATE` 存储；接口返回 ISO-8601。所有业务时间使用同一个 `Clock`/时区配置，便于测试。

### 前端

- React + TypeScript + Vite；包管理器 `pnpm`；Node 22+。
- React Router、TanStack Query、Zustand、Axios、Ant Design 5、`@ant-design/icons`、ECharts（仅仪表盘/统计）、dayjs。
- 一个 React 应用，两个布局：
  - C 端：`/`、`/courses`、`/courses/:id`、`/learn/:courseId/:lessonId`、`/check-in`、`/leaderboard`、`/profile`、`/users/:id`、`/messages`、`/settings/*`；
  - 管理端：`/admin/*`，懒加载，左侧菜单按权限显示。
- 移动端自适应（优先保证 375px 宽度可用）；C 端不能做成后台表格风格，应有清晰的学习激励视觉（积分、连续天数、段位、进度）。
- 所有表单/请求使用共享类型；全局 Axios 拦截器负责 access token、`X-Org-Id`、`X-Trace-Id`、401 自动刷新、错误提示与 traceId 展示。
- 不使用 `dangerouslySetInnerHTML` 渲染 Markdown；Markdown 渲染必须关闭原始 HTML 或做安全净化。
- 前端必须使用真实 API，不得用写死数据冒充功能；开发种子数据由后端提供。

### 工程约束

- 不拆微服务，不做多 Maven 模块；后端单个 Spring Boot 应用，包按业务功能划分。
- 不伪造功能：关键接口、权限、积分、结算、排行、审计、确认令牌、短信 Mock 都要真实工作。
- 测试必须可独立运行：后端 JUnit 5 + AssertJ + Mockito；MySQL/Redis 集成测试使用 Testcontainers（无 Docker 时至少能跑 Mock/单元测试并说明）；前端 Vitest + React Testing Library；关键 E2E 可选 Playwright。
- 所有接口使用 `/api/v1` 前缀；使用统一响应结构和统一错误码。
- 页面文案使用简体中文，代码标识符使用英文。

## 2. 角色、组织与 RBAC

- 角色（全局定义）：`PLATFORM_ADMIN`、`ORG_ADMIN`、`TEACHER`、`STUDENT`。
- 权限使用 `sys_permission` 表、`sys_role_permission` 表；权限码形如 `org:member:manage`、`course:create`、`course:update`、`course:publish`、`audit:read`、`points:adjust`、`ranking:rebuild`、`rule:manage`。接口用 `@PreAuthorize("hasAuthority('...')")` + 业务层的组织归属校验，不能只靠前端隐藏按钮。
- 用户是统一账号；`org_member` 表示某用户属于某组织，`org_member.role_id` 表示其在该组织的角色；`user_global_role` 只用于 `PLATFORM_ADMIN`。一个用户可以在组织 A 是教师、组织 B 是学生，也可以属于多个组织。
- 当前组织：所有组织内接口必须携带 `X-Org-Id`；从 JWT 得到用户后，校验该用户是否为该组织成员、是否具备对应权限。缺失/无权限/跨组织访问分别返回清晰的 400/403/404，禁止 IDOR。
- `GET /auth/me` 返回：用户基本信息、全局角色、各组织成员关系与角色、当前可切换组织列表、隐私设置摘要。
- 平台管理员可以在管理端访问任意组织；普通用户只能访问自己所属组织。
- 种子数据：至少 1 个平台管理员、2 个组织、每组织 1 个组织管理员、2 个教师、若干学生；开发密码只允许出现在 `application-dev.yml` 或启动初始化脚本中，不进入生产配置。

权限矩阵（最低要求）：

| 能力 | PLATFORM_ADMIN | ORG_ADMIN（本组织） | TEACHER（自己课程） | STUDENT |
| --- | --- | --- | --- | --- |
| 组织 CRUD | ✓ | 读/改本组织 | 读 | 读自己所属组织 |
| 成员与角色管理 | ✓ | ✓ | 只读自己课程学生 | — |
| 课程 CRUD | ✓ | ✓ | ✓ | — |
| 课程发布/下架 | ✓ | ✓ | ✓ | — |
| 学习、打卡、积分 | — | — | 查看自己课程学习数据 | ✓ |
| 积分调整 | ✓ | — | — | — |
| 排名/结算重建 | ✓ | — | — | — |
| 查看操作日志/审计 | 全平台 | 本组织 | 自己课程的有限视图 | — |
| 查看全链路 Trace | 全平台 | 本组织 | 自己课程相关 | — |

## 3. 认证、短信与账号安全

### 3.1 登录/注册

- 注册：`POST /api/v1/auth/register`，参数为手机号、短信验证码、密码、昵称、协议版本/同意标记；手机号唯一，用户名可自动生成或由用户输入；创建后默认没有组织，由组织管理员添加。
- 密码登录：`POST /api/v1/auth/login/password`，支持手机号或用户名 + 密码；错误统一提示，不暴露账号是否存在；限制失败次数。
- 短信登录：`POST /api/v1/auth/login/sms`，手机号 + 验证码；未注册手机号在勾选协议后自动注册（`autoRegister=true` 的语义），并返回 `isNewUser`。
- 短信注册或 SMS 自动注册的账号可没有密码；允许之后在「账号安全」设置密码。
- 短信发送：`POST /api/v1/auth/sms/send`，参数包括 `phone`、`scene`（`REGISTER`、`LOGIN`、`BIND_PHONE`、`CHANGE_PHONE`、`RESET_PASSWORD`、`CONFIRM_ACTION`）、可选 `captcha`。验证码 6 位、5 分钟有效、单次使用，Redis 存哈希；同手机号 60 秒内不可重发、每日最多 10 次、同 IP 限制；验证最多 5 次。
- 阿里云短信：使用官方 SDK，配置 `sms.aliyun.access-key-id`、`access-key-secret`、`sign-name`、`template-code`、`region-id`；实现 `SmsSender` 接口，`AliyunSmsSender` 为生产实现，`MockSmsSender` 为 dev/test 实现（不打印真实验证码到生产日志）。密钥只从环境变量/Secret 注入。
- 账号注册/登录/退出/改密/改手机号/绑定手机/注销都需要审计（不含密码或验证码明文）。

### 3.2 Token 与会话

- Access Token：JWT，30 分钟；放在 `Authorization: Bearer <token>`；包含 `sub`（userId）、`sid`（sessionId）、`ver`（tokenVersion/会话版本）。
- Refresh Token：高熵随机字符串，只在 Redis 保存 SHA-256 哈希；有效期 30 天；一次一换（rotation），检测重复使用并撤销整个会话；绑定 `deviceId`、`clientType`（WEB/APP/MINI_PROGRAM）、User-Agent/IP。
- Web 登录将 Refresh Token 放入 `HttpOnly; Secure; SameSite=Lax` Cookie（生产 HTTPS）；API 客户端（未来 App/小程序）可在登录/刷新请求体中获取 refreshToken，并带 `X-Client-Type` 与 `deviceId`。Refresh 端点必须同时兼容 Cookie 和请求体，并校验来源/Origin。
- 登出撤销当前会话；修改密码后递增会话版本或撤销其他会话；`/users/me/sessions` 查看会话并支持注销单个/全部设备。
- JWT 过滤器不信任 token 里直接写死的权限；按请求从缓存/数据库加载当前角色权限（缓存可带短 TTL，变更后失效）。
- CSRF：`Authorization` 头的 API 不使用 Cookie 作为认证；Refresh Cookie 端点做 Origin 校验与 SameSite 保护。

### 3.3 重要操作二次确认

- 需要二次确认的操作至少包括：
  - 用户：修改密码、修改手机号、注销账号、退出全部设备、导出个人数据（如实现）；
  - 管理端：调整用户积分、修改用户角色/禁用用户、删除课程/组织、触发结算重放/排名重建、修改积分或段位规则。
- 二次确认必须由服务端强制，不允许只做前端 `window.confirm`：
  1. `POST /api/v1/security/confirmations`，携带 `action`、`resourceType`、`resourceId`、`payloadHash`、`reauthMethod`（PASSWORD 或 SMS）和重新验证凭证（当前密码或当前绑定手机收到的验证码）；
  2. 验证通过后返回一次性 `confirmToken`（Redis 存储，TTL 5 分钟，绑定 userId、action、resource、payloadHash）；
  3. 真正执行操作的接口要求 `X-Confirm-Token`，服务端原子校验并消费；Token 缺失、过期、用途不符或请求内容被改动时返回 428/409；
  4. 确认动作与最终操作都必须写审计日志。
- 前端：重要操作使用明确的确认弹窗，展示影响范围、要求重新输入密码或短信验证码；不能把 Token 存在 localStorage。
- 短信登录用户无密码时，重新验证应走短信验证码。

## 4. 个人主页、隐私与账号设置

- 用户表字段：id、username、phone、passwordHash（可空）、nickname、avatarUrl、bio、status、phoneVerified、lastLoginAt、createdAt、updatedAt、deletedAt（软删）。
- 个人主页展示：头像、昵称、简介、所属组织角色、当前积分、当前段位、当前总排名、连续学习天数、最长连续天数、已学课程数、最近学习/打卡概览、已获得的里程碑或徽章（可由后端根据连续天数/段位派生，不要求单独做徽章表）、点赞/收藏课程（按隐私设置）、最近学习记录。
- 自己的主页：`/profile`；他人主页：`/users/:id`，必须按隐私设置过滤；手机号只对本人显示完整值，其他场景脱敏。
- 设置页必须提供：
  - 资料设置：昵称、头像 URL、简介；
  - 隐私设置：`profileVisibility`（PUBLIC/ORG_ONLY/PRIVATE）、`showInLeaderboard`、`showLikedCourses`、`showFavoriteCourses`、`showLearningStats`、是否允许被搜索等；每项开关的后端过滤都要真正生效；
  - 账号安全：修改密码、绑定/修改手机号、查看登录会话、退出其他设备、注销账号（二次确认）；
  - 偏好设置：站内信/学习提醒等消息偏好（与消息系统联动或至少存储并在发消息时尊重）。
- 关闭排行榜展示后：不参与公开榜单、不展示段位；自己的排行榜接口返回 `hidden: true` 和空排名，前端显示“你已隐藏排行”。隐私设置修改后必须清理/失效相关缓存。

## 5. 课程主系统：组织、教师、章节、课时、选课、学习进度

- 课程实体：id、orgId、teacherId（负责教师）、title、subtitle/summary、coverUrl、category、difficulty（BEGINNER/INTERMEDIATE/ADVANCED）、tags（JSON 或关联表）、status（DRAFT/PUBLISHED/ARCHIVED）、publishedAt、createdBy、createdAt、updatedAt。课程归属一个组织、一个负责教师。
- 章节/课时：`course_chapter`（courseId, title, sortOrder）与 `course_lesson`（id、courseId、chapterId、title、contentMd、contentType（MARKDOWN/TEXT）、allowPreview、rewardPoints 默认 10、sortOrder、status）。课时内容使用安全的 Markdown 文本，不存视频文件。
- 课程生命周期：教师/组织管理员创建草稿 → 编辑章节与课时 → 发布 → 下架/归档。学生只能看到 `PUBLISHED` 课程；草稿和归档只对教师/管理员可见；非本组织用户不可见。
- 选课：`POST /api/v1/courses/{id}/enroll`（学生）；`course_enrollment` 唯一 `(courseId, userId)`；取消/退课按合理状态处理；只有报名学生可学；教师/管理员可查看报名列表。
- 学习进度：`POST /api/v1/learning/lessons/{lessonId}/start`（可选）与 `/complete`；完成必须校验：当前用户已报名、课程已发布、课时属于课程；服务端记录完成时间、`studyDate`、来源请求；同用户同课时重复完成不重复加分。完成记录须幂等（唯一约束/幂等键）。
- 学生端显示：我的课程、继续学习、每门课程进度（已完成/总课时）、最近学习；学习页显示章节、课时内容、上一节/下一节、完成按钮。
- 管理端教师/管理员可查看课程的学员列表、学习进度摘要；数据必须按课程所属组织隔离。
- 前端课程卡片提供点赞、收藏入口；课程详情显示师资、组织、章节列表、学习人数、点赞/收藏数。

## 6. 点赞收藏与搜索

### 6.1 点赞收藏

- 首期目标对象：**课程**。数据模型采用 `targetType` + `targetId` 的可扩展设计，但本阶段只实现 `COURSE`。
- 接口：`POST/DELETE /api/v1/courses/{id}/like`、`POST/DELETE /api/v1/courses/{id}/favorite`（或等价幂等 toggle）；`GET /api/v1/users/me/likes`、`/favorites`；课程详情返回计数和当前用户是否点赞/收藏。
- 数据库唯一约束保证幂等并发安全；计数可通过事务内原子更新/计数表维护，缓存只读；点赞收藏列表按隐私设置展示。
- 只能操作已发布、当前组织且对用户可见的课程。

### 6.2 搜索

- 面向学生和教师：按关键词搜索当前组织内的已发布课程，支持分类、难度、教师、标签、排序（相关度/最新/热门）、分页。
- 首期不引入 Elasticsearch：使用 MySQL 8 的全文索引（优先使用 `ngram` parser）或规范化关键词 + `LIKE` 后备；将搜索封装为 `CourseSearchService`，接口/实现分离，便于后续替换。Redis 缓存热点关键词；不得依赖外部搜索引擎才能运行。
- 管理端可搜索跨组织课程/用户（按权限限制）；C 端不能越过组织隔离。
- `GET /api/v1/search/courses?keyword=&orgId=&category=&difficulty=&teacherId=&sort=&page=&pageSize=`；返回分页结果；空关键词支持热门/最新列表。

## 7. 学习打卡、积分、连续奖励与结算

### 7.1 定义

- **有效学习日**：`studyDate` 当天至少有一条首次完成的课时记录（`lesson_completion`）；`studyDate` 由服务端按 Asia/Shanghai 计算，不能由前端指定。
- **每日打卡**：`daily_checkin` 每用户每 `studyDate` 唯一；记录 `primaryCourseId`、`primaryOrgId`、`source`（MANUAL/AUTO）、`checkedInAt`。用户可通过打卡按钮确认；若当天已有有效学习而用户未手动打卡，结算时自动补记；没有有效学习则不能打卡、不能获得积分。
- **主课程**：当天最早完成的课时所属课程；若同一时间有多条，按完成记录 id 升序。主组织取主课程的 orgId。

### 7.2 默认规则（必须存规则版本，不要散落硬编码）

以 `points_rule_set`（version、effectiveFrom、configJson、status）保存规则；每次结算与账本条目记录 `ruleVersion`。默认规则如下：

| 规则 | 默认值 |
| --- | --- |
| 首次完成课时积分 | `lesson.rewardPoints`（默认 10），每个用户每课时仅首次有效 |
| 每日课时积分上限 | 50（按完成时间顺序分配；超出部分不再奖励） |
| 有效学习日基础分 | 5 |
| 连续学习日奖励 | streak 1–2 天 +0/天；3–6 天 +2/天；7–13 天 +5/天；14–29 天 +8/天；≥30 天 +10/天 |
| 连续里程碑奖励 | 第 3/7/14/30/60/100 天：+10/+30/+60/+150/+300/+500（每个连续周期一次；断签重新开始后可再次获得） |
| 断签 | 下个有效学习日 streak 重置为 1；不做补签 |
| 未学习 | 无基础分、无连续奖励；不产生结算账本 |

- 每个有效日的积分 = 课时积分（封顶后）+ 有效日基础分 + 连续日奖励 + 里程碑奖励（如有）。
- 积分归属：课时积分归到对应课程/组织；基础分、连续奖励、里程碑归到当天主课程/主组织。
- 所有规则参数存数据库并可由平台管理员查看/调整（调整需二次确认 + 审计 + 新版本）；代码中只保留默认值常量用于初始化和测试。

### 7.3 结算

- 定时任务在每天 00:10（Asia/Shanghai）结算前一天；提供平台管理员手动重试/重放接口（需确认与审计）。
- 结算流程：创建/锁定 `daily_settlement`（按 studyDate 唯一）→ 计算每个有效用户 → 生成 `points_ledger`（幂等 bizKey）→ 更新汇总表/连续天数 → 生成消息 → 失效榜单缓存 → 记录审计。可用 Redis 锁防止多实例并发，但正确性最终由数据库唯一约束保证。
- 必须处理：同一天重复执行不重复发分；一个用户多次学习只结算一次；跨天、时区边界、空用户、课程下架后历史积分保留、迟到请求不追溯（记录服务端接收时间）。
- 失败可重试：批次状态 `PENDING/RUNNING/SUCCESS/FAILED`；失败时保留已完成幂等结果；已完成批次的重新计算应返回差异报告，不得静默改写账本；纠错通过新的调整账本条目完成。

### 7.4 积分账本（可审计可回溯）

- `points_ledger` 为追加写、不可修改/删除；字段至少：id、userId、orgId、courseId、studyDate、entryType（LESSON_REWARD、DAILY_BASE、STREAK_DAILY、STREAK_MILESTONE、ADMIN_ADJUSTMENT、RECONCILIATION_ADJUSTMENT 等）、delta（整数）、bizKey（唯一）、settlementId、ruleVersion、traceId、reason、createdAt。
- 每个业务事件对应稳定 `bizKey`（如 `LESSON:<completionId>`、`BASE:<userId>:<date>`、`STREAK_DAILY:<userId>:<date>`、`MILESTONE:<userId>:<streakStartDate>:<threshold>`）；重复执行不重复入账。
- 汇总表（可按账本重建）：`user_points_summary(userId,totalPoints,effectiveDays,lastStudyDate)`、`user_course_points_summary(userId,courseId,orgId,totalPoints)`、`user_org_points_summary(userId,orgId,totalPoints)`；更新必须与账本写入在同一事务或可重放补偿。
- 管理端提供：按用户/日期/类型/组织查账本；查看某次结算批次明细；余额核对（账本求和 = 汇总）；管理员调分：必填原因、二次确认、写 ADMIN_ADJUSTMENT 账本、写审计；不得直接 UPDATE 汇总余额。
- 用户可在「积分明细」看到每一笔来源、时间、增减；不展示其他用户账本。

## 8. 排名、段位与连续奖励展示

### 8.1 排名口径

- 首期：`ALL_TIME` 累计榜。表结构保留 `periodType` 以备周/月/赛季扩展，但本期只启用总榜。
- 三个范围：
  - **课程榜**：`user_course_points_summary` 中该课程积分，按课程维度排序；用户须在课程中有积分；
  - **组织榜**：`user_org_points_summary` 中该组织积分；
  - **全部榜**：`user_points_summary` 中全部积分。
- 只统计最近一次已完成的日结算积分；当天未结算的完成记录不进入榜单。页面展示「最近结算时间」。
- 排名采用标准竞争排名 `RANK()` 语义：同分同名次，后续名次按 `1,2,2,4`；展示列表同分时 `effectiveDays DESC, userId ASC` 稳定排序。
- 只对有效积分 > 0 的用户入榜；隐藏排行榜的用户不进入公开榜单、计入分母时也不包括隐藏用户；自己的查询返回 `hidden=true`。隐私开关变更后缓存失效。
- 查询时必须带范围参数（`scope=COURSE|ORG|GLOBAL` + 对应 `scopeId`），并校验用户访问该范围权限：课程榜仅该课程学生/教师/管理员；组织榜仅该组织成员与平台管理员；全部榜登录后可看。
- 返回：分页/前 N 名（默认 Top 50，可 `limit`）、当前用户 `myRank`（即使不在前 N 也返回）、`totalRanked`、`tier`、`points`、`lastSettledAt`。接口示例：`GET /api/v1/leaderboards?scope=COURSE&scopeId=...&limit=50`。

### 8.2 段位

- 默认按**全部榜当前排名百分位**：`p = rankNo / totalRanked`；`p <= 0.01` 钻石；`0.01 < p <= 0.05` 铂金；`0.05 < p <= 0.20` 黄金；`0.20 < p <= 0.50` 白银；其余青铜。阈值存 `tier_rule` 表，可配置；档位至少包含 code、name、minPercentile/maxPercentile、order、颜色。
- 未入榜/隐藏用户：`tier=null` 或 `UNRANKED`；前端显示「未上榜」或「已隐藏」。
- 课程榜和组织榜展示各自名次；段位徽章使用全局段位（与明确定义保持一致）；不要在不同接口返回互相矛盾的段位。
- 结算后若段位变化，写入消息中心（如「恭喜晋升铂金」）；排名变化可在结算任务中生成消息，非必须逐名通知，但至少记录段位变化和重大连续里程碑。
- 性能：榜单查询使用汇总表 + 合适索引（如 `(scopeId, totalPoints DESC)`）；Top N 使用 Redis 短 TTL 缓存（版本键包含最近结算批次/隐私版本）；Redis 只做缓存，MySQL 是事实来源；提供管理员手动清缓存/重建接口。

## 9. 全链路追踪、操作日志与审计

### 9.1 TraceId

- 每个请求的入口 Filter：读取 `X-Trace-Id`（合法 16–64 位字母数字/连字符则沿用），否则生成 32 位随机值；写入 MDC 的 `traceId`、响应头 `X-Trace-Id` 和统一响应体 `traceId`。
- 前端每个请求带 `X-Trace-Id`（新 UUID 或同一用户操作链）；错误 toast 必须显示 `traceId`；管理端可按 traceId 搜索。
- 日志 pattern 包含 traceId；线程池/异步任务/定时任务/消息处理必须显式传播或新建 traceId；审计、积分账本、消息 outbox、确认操作都带 traceId。日志不得包含密码、验证码、Token、完整手机号/身份证等敏感值。
- 预留 OpenTelemetry/Micrometer 接入点；本期不要求部署 Collector，但 traceId 必须贯穿 Web → Service → DB 审计/账本 → 异步任务。

### 9.2 操作日志与审计

- 对**所有改变数据的 API 请求**（POST/PUT/PATCH/DELETE）以及认证安全事件（登录成功/失败、注册、退出、改密、改手机号）写审计；管理员查询审计/积分账本等敏感读操作也要记录。
- `audit_log` 字段至少：id、traceId、actorId、actorType（USER/ADMIN/SYSTEM）、orgId、action、resourceType、resourceId、result（SUCCESS/DENIED/FAILED）、beforeJson、afterJson、reason、ip、userAgent、createdAt。密码/验证码/Token 不写入；手机号等敏感字段脱敏。
- 审计为追加写；**不得提供修改/删除审计的 API**；权限仅平台管理员可查看全平台，组织管理员可看本组织，教师仅自己课程相关。管理端页面：筛选（用户、动作、时间、traceId、结果）、分页、详情抽屉、同一 traceId 的链路时间线。
- 重要操作（二次确认列表）必须保证业务成功/失败都有审计；关键业务审计建议与业务操作同事务或通过 outbox 保证不丢。
- 管理端提供 `GET /api/v1/admin/audit-logs`、`GET /api/v1/admin/traces/{traceId}`（聚合审计/关键事件）、积分账本、结算批次、排名重建等接口；非授权角色 403。

## 10. 消息中心与多端同步预留

- 站内消息表 `message_inbox`（id 递增 BIGINT、userId、type、title、content、bizType、bizId、payloadJson、isRead、readAt、createdAt、traceId）；唯一键防止同一事件重复投递；`message_outbox`（事件 ID、类型、聚合 ID、payload、状态、重试次数、createdAt）用于可靠生成消息。结算、里程碑、段位变化、平台公告通过 outbox/事件产生消息。
- 接口：`GET /api/v1/messages?cursor=&limit=`（按 id 倒序/游标）、`GET /api/v1/messages/sync?afterId=`（增量）、`GET /api/v1/messages/unread-count`、`POST /api/v1/messages/{id}/read`、`POST /api/v1/messages/read-all`。用户只能读自己的消息。
- 消息中心页面支持未读标记、全部已读、分页/加载更多；顶部铃铛显示未读数；结算产生新消息后可刷新。
- 为后续小程序/App：REST 增量同步 + 游标是必须的；实时 WebSocket/SSE 不是本期阻塞项，可预留接口/事件；不要把状态只放在浏览器内存；refresh token 支持非 Cookie 客户端；API 不依赖 Web 页面路由；`deviceId`/`clientType` 字段保留。
- 管理端可发送组织/全平台公告（可选加分项），公告进入用户消息中心。

## 11. 管理后台页面（`/admin`）

至少包含：

1. `/admin/dashboard`：概览卡片（组织数、用户数、课程数、今日/昨日有效学习、今日结算积分、Top 课程/排行摘要）、图表（ECharts，至少 1–2 个）。
2. `/admin/orgs`：组织列表、创建/编辑/停用；组织详情。
3. `/admin/orgs/:id/members`：成员列表、按用户名/手机号添加成员、分配角色（ORG_ADMIN/TEACHER/STUDENT）、禁用/移除、组织管理员只能管理本组织。
4. `/admin/courses`：课程列表（当前组织/跨组织按权限）、创建、编辑、章节/课时管理、发布/下架；教师只能操作自己课程。
5. `/admin/users`（平台管理员）：用户查询、状态、全局角色、积分概览、强制下线等。
6. `/admin/points`：积分账本查询（用户、日期、类型、组织）、管理员调分（二次确认 + 原因）、余额核对。
7. `/admin/settlements`：结算批次列表、状态、明细、手动重试/重放（二次确认），显示结算规则版本和 traceId。
8. `/admin/leaderboards`：各范围榜单预览、最近结算时间、缓存清理/重建。
9. `/admin/audit` 与 `/admin/traces`：操作日志列表、筛选、详情、按 traceId 查看链路时间线。
10. `/admin/rules`：积分规则版本、段位阈值；修改需二次确认并审计；展示当前生效版本。

管理端必须根据权限显示菜单和按钮；所有写操作走真实 API；破坏性操作有确认弹窗与原因输入。

## 12. C 端页面（`/`）

至少包含：

- **登录/注册页**：密码登录、短信登录、注册；短信验证码倒计时；协议勾选；错误提示；登录后按角色跳转（普通学生进入 C 端；管理员/教师可进入管理后台入口）。
- **首页**：组织切换器（放在顶部）、今日打卡卡片/连续天数、当前积分/段位/排名、继续学习、已选课程、推荐/最新课程、消息入口、小型排行榜摘要。
- **课程列表/搜索**：关键词、分类/难度筛选、排序、分页；卡片展示封面、标题、教师、组织、学习人数/点赞收藏统计。
- **课程详情**：课程信息、教师/组织、章节与课时、报名/开始学习、点赞/收藏、已报名状态、我的进度。
- **学习页**：左侧/上方章节导航，课时 Markdown 内容，完成课时按钮（幂等提示），进度；完成后引导打卡；显示今日是否已打卡/待结算提示。
- **打卡中心**：今日打卡状态与按钮、月历/日历（已打卡/有效学习/未打卡）、连续天数与最长记录、下一里程碑进度、积分规则说明、打卡记录；无有效学习时不能打卡并给出明确提示。
- **排行榜**：课程/组织/全部三个 Tab；课程与组织范围选择器；Top 排名展示（前三名突出）、我的排名行、段位徽章、最近结算时间；隐藏排行时显示明确提示。
- **个人主页**：自己主页与 `/users/:id` 他人主页；统计、段位、连续天数、已学课程、点赞/收藏（按隐私）；编辑资料入口。
- **设置**：资料、隐私、账号安全、会话/设备、通知偏好；修改密码/手机号/注销等进入二次确认流程；展示当前登录设备并支持退出其他设备。
- **消息中心**：未读数、消息列表、单条/全部已读、加载更多；支持从顶部铃铛进入。
- **状态与体验**：Skeleton/加载中、空状态、错误重试、成功反馈；点赞/收藏乐观更新并失败回滚；移动端 375px 可用；表单校验清晰；无糟糕的默认浏览器弹窗。

## 13. 接口、响应与实现细节

- 统一响应：`{ "code": 0, "message": "ok", "data": ..., "traceId": "...", "timestamp": 176... }`；错误使用非 0 `code` + 合适的 HTTP 状态码；字段校验错误返回 `errors` 列表；错误文案中文且不泄露内部异常。
- 分页：`{ "items": [], "page": 1, "pageSize": 20, "total": 100 }`；游标消息分页使用 `nextCursor`/`hasMore`。
- 必要请求头：`Authorization: Bearer`、`X-Org-Id`、`X-Trace-Id`；登录/刷新可带 `X-Client-Type`、`X-Device-Id`。
- Idempotency：注册/登录短信消费、课时完成、打卡、报名、点赞/收藏、结算、确认 Token 都必须在服务端幂等；数据库唯一约束优先。
- 输入校验：手机号格式、分页上限、排序白名单、Markdown 长度、理由长度等；禁止把用户输入拼入 SQL/表名。
- 首页/管理端数据不得用假数据；写操作必须真实落库；创建/更新返回最新 DTO。
- 提供 OpenAPI 文档（开发环境可访问）；README 说明启动步骤、环境变量、种子账号、核心规则和已知限制。
- 默认用 JSON 存 tags/HTML 之外的扩展数据；时间字段使用 ISO 8601；密码只在请求体中出现，不进入日志。
- 所有表有主键、必要唯一键、外键/逻辑关联与索引；金额积分用整数；不要用浮点数表示积分。
- 开发环境通过 Docker Compose 启动 MySQL 8、Redis 7；提供 `.env.example`；后端 dev profile 可用 Mock 短信；提供示例种子数据（组织、教师、学生、课程、章节、课时）。
- 生产配置不提供默认密码；`prod` profile 缺失 Secret 时启动失败或明确报错。

## 14. 测试与验收（必须实际运行）

至少实现并通过以下测试/场景：

**后端单元/集成测试**

1. 密码注册/登录、短信登录（Mock）、未注册手机号自动注册、错误验证码/过期/重放、发送频率限制。
2. RBAC：学生不能访问管理端接口；教师只能管理自己的课程；组织 A 管理员不能访问组织 B 数据；平台管理员可跨组织；`X-Org-Id` 缺失/伪造返回正确错误。
3. 组织切换后课程、榜单、成员数据隔离正确。
4. 课程 CRUD、发布/下架；只有已报名学生可完成课时；重复完成幂等；未发布/归档不可学。
5. 点赞/收藏幂等并发、计数正确、列表只返回可见课程、隐私设置生效。
6. 搜索只在当前组织已发布课程中；分页/排序/筛选正确；无 ES 也可运行。
7. 打卡：无有效学习不能打卡/无积分；有效学习可手动/自动打卡；同用户同日唯一；重复请求不重复积分。
8. 积分规则：课时积分仅首次、每日课时上限 50、基础分、连续日阶梯、里程碑、断签重置；跨日后规则正确。
9. 结算：同一天批处理重复执行不重复发分；失败重试；已完成批次重算只给差异报告；账本与汇总可对账；账本不可改删。
10. 排行：课程/组织/全部榜正确；只读已结算积分；同分并列/稳定排序；隐藏用户不出现；段位百分位边界正确。
11. 重要操作：确认 Token 缺失/过期/内容被篡改/重复使用均拒绝；审计有成功与失败记录；管理员调分有原因、账本和审计。
12. 审计/追踪：请求带 traceId、响应带 traceId、审计可按 traceId 查询；日志无密码/验证码/token。
13. 消息：结算事件生成消息，未读数/已读/游标同步正确，不能读取他人消息。
14. 个人主页隐私：关闭展示后公开接口过滤；本人仍可见自己的设置。
15. 管理员规则/排名缓存更新后结果一致，缓存可重建。

**前端测试/E2E（至少覆盖关键路径）**

- 登录/注册/SMS 倒计时/协议勾选/错误提示；
- 组织切换导致课程列表变化；
- 搜索、课程详情、报名、完成课时、打卡、积分/排行榜/个人主页展示；
- 无权限路由/菜单不显示，直接访问 403 页面；
- 重要操作弹窗与重新验证流程；
- 消息未读与已读。

**最终验证命令**

- 后端：`mvn test`（至少单元测试；如 Docker 可用，运行 Testcontainers 集成测试）；`mvn -DskipTests package`。
- 前端：`pnpm lint`（如配置）、`pnpm test`、`pnpm build`。
- 运行：按 README 的 Docker Compose/本地命令启动后端和前端，按种子账号手动验证一条完整闭环并记录结果。

## 15. 实施顺序

请按以下顺序推进，每完成一个阶段就运行相关测试并汇报结果，不要一次性堆完所有 UI 再修bug：

1. **Stage 0**：输出简短的架构/数据模型/接口清单与假设；创建 Maven/React 工程、Docker Compose、Flyway 初始 schema、统一响应/异常/TraceId、基础健康检查。
2. **Stage 1**：用户、RBAC、Spring Security、JWT/Refresh、短信 Mock/阿里云适配、组织与成员、组织切换、个人资料/隐私/会话；实现种子数据。
3. **Stage 2**：课程/章节/课时、选课、学习进度、点赞收藏、搜索、教师/组织管理接口及对应 C 端/管理端页面。
4. **Stage 3**：打卡、积分规则/账本、连续奖励、日结算任务、汇总、排名/段位、榜单接口与页面；补齐幂等与对账测试。
5. **Stage 4**：操作日志/审计、全链路 Trace 查询、二次确认、管理员调分/结算重放/规则配置、管理后台完整页面。
6. **Stage 5**：消息 outbox/inbox、未读/已读/游标同步、结算消息；前端消息中心与轮询/实时预留；测试、README、运行验证与已知限制清单。

## 16. 交付标准

- 根目录 `README.md` 能让一个陌生人从零启动前后端、登录种子账号并复现核心流程。
- 核心业务不依赖 mock/假数据；短信 dev mock、外部环境配置清楚。
- 所有关键不变量由测试覆盖；测试实际通过，而不是只写测试文件。
- 不要把“以后做”的核心功能写成空壳；本期不做的 Agent 只保留清晰的边界和扩展点。
- 最终汇报：完成的模块、运行的测试命令及结果、启动方式、种子账号、未解决的问题/假设。

---

## 三、分阶段追加提示词

> 如果你的 AI 工具上下文有限，可以先发「主提示词」，之后按阶段追加下面这些提示词。

### 阶段 0：方案与骨架

```text
请先只做 Stage 0：
1. 阅读需求，输出一页实施计划：模块、关键表、接口分组、风险与默认假设；
2. 初始化 backend（Spring Boot 3.5/Java 21/Maven）、frontend（React+TS+Vite+pnpm）与根目录 docker-compose（MySQL 8、Redis 7）、.env.example；
3. 建好统一响应、全局异常、traceId Filter、Flyway、基础健康检查、CORS/安全配置骨架；
4. 不要一次写完所有业务；完成后运行后端编译与前端 build，并列出下一步。
```

### 阶段 1：认证、RBAC、组织与个人设置

```text
继续 Stage 1：
实现用户/组织/成员/角色权限表与种子数据，Spring Security + JWT/Refresh + Redis 会话、密码与短信登录注册（Mock 短信 + 阿里云适配）、组织切换（X-Org-Id）、个人资料/隐私设置/账号安全/会话管理、二次确认 Token 基础设施。
必须补充测试：登录注册、验证码限流与重放、RBAC 跨组织拒绝、个人隐私可见性。
提供对应 C 端登录/注册/设置页面和管理端登录/组织/成员管理页面。完成后运行测试并汇报。
```

### 阶段 2：课程、学习、点赞收藏、搜索

```text
继续 Stage 2：
实现组织-教师-课程-章节-课时、选课、学习进度、课程发布/下架、点赞/收藏、MySQL 课程搜索。
实现教师/组织管理后台课程管理、学生 C 端课程列表/详情/学习页/搜索/点赞收藏；遵守组织隔离与教师归属权限。
补充幂等、权限、计数和搜索测试；完成相关前端页面并运行 build/test。
```

### 阶段 3：打卡、积分、连续奖励、结算、排名与段位

```text
继续 Stage 3，重点实现玩法闭环：
- 打卡（有效学习日、手动/自动、日唯一、日历）
- 可配置积分规则、连续学习阶梯奖励、里程碑、断签
- 每日 00:10（Asia/Shanghai）结算任务、幂等重试、不可变积分账本、汇总表
- 课程/组织/全部三个榜单、并列排名、段位百分位、隐私隐藏、缓存与重建
- 管理端结算批次/积分账本/排行预览，C 端打卡中心/排行榜/积分明细
必须写测试：规则边界、跨天、重复结算、同分、段位边界、隐藏用户、账本对账。完成后运行后端/前端测试并汇报。
```

### 阶段 4：审计、全链路 Trace、二次确认与管理后台

```text
继续 Stage 4：
实现所有写操作与认证事件的审计、按 traceId 的链路查询、管理员调分/结算重放/规则修改/删课程等二次确认 Token 强制校验，以及管理后台的仪表盘、用户、积分、结算、榜单、审计、Trace、规则页面。
确保审计不可通过 API 修改/删除、日志脱敏；补充权限与确认 Token 测试；完成管理端构建与测试。
```

### 阶段 5：消息同步与最终验收

```text
继续 Stage 5：
实现 outbox/inbox 消息、未读/已读/游标增量同步、结算/段位/连续里程碑消息、消息中心页面与未读铃铛；为小程序/App 预留 REST 同步与实时通道接口。
运行全部后端/前端测试和构建，补充 README、种子账号、API 文档、已知限制；按主提示词的验收清单逐项自查并给出结果。
```

---

## 四、如果只想用一句话启动

```text
请在空仓库中按 docs 里的主提示词开发一个 Java 21 + Spring Boot 3.5 + MySQL 8 + Redis 7 + Spring Security RBAC + React 的学习成长平台；先完成 Stage 0 计划和骨架，再按阶段实现组织/课程/打卡/积分账本/日结算/课程-组织-全部排行/段位/连续奖励/审计/trace/二次确认/短信登录与个人隐私设置，并确保测试和前端构建通过。不要接 LLM/Agent，后续 AI 能力只通过 open-platform Maven 坐标接入。
```
