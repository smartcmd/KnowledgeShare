# 干货铺 · 知识分享社区

作者用 Markdown 记录经验，读者可以关注、点赞、收藏，在阅读时核对 AI 回答的出处。干货模式会解释可疑推广为何被折叠，读者可以展开原文或请管理员复核。

[访问社区](https://sing.daoge.me/) · [接口文档](docs/api.md) · [部署与恢复](docs/operations.md) · [验收记录](docs/verification.md)

![干货铺首页](docs/home.png)

## 试用路线

1. 从首页切换推荐、最新、热门或按话题筛选。选择右上角的登录，再选择注册。
2. 打开《把一天还给自己》，提问“作者上午的专注时间是什么时候”。点击回答中的绿色引文，原文段落会高亮。试问文中没有提及的细节，对比回答。
3. 关注作者，在关注页浏览更新。收藏、取消收藏后可在收藏页核对结果。
4. 用写文章入口选择话题和封面，编辑、预览、存草稿或发布。在头像下的创作中心查看数据、修改文章或撤回。
5. 管理员可从头像菜单查看反馈依据、折叠或恢复文章、停用账号、追溯审核记录。登录后可直接打开 [管理后台](https://sing.daoge.me/#/admin)。

默认示例内容包括 8 位虚构作者、12 篇文章和模拟阅读与互动记录。首次启动时将 `SEED` 设为 `false` 可以使用空白社区。已有文章时不会重复导入。

## 启动

在安装了 Docker Engine 和 Compose v2 的 Linux 机器上执行。完整集成环境以 x86_64 为验证目标。默认仅监听本机 18630 端口。

```sh
sh deploy/init.sh
# 在 .env.app 中配置服务地址、模型名和凭证
bash deploy/build.sh
curl -fsS http://127.0.0.1:18630/api/health
```

初始化会生成权限为 600 的 `.env` 和 `.env.app`，已有文件保持原样。管理员用户名为 `admin`，首次建库时密码来自 `ADMIN_PASSWORD`。本机纯 HTTP 开发时设置 `COOKIE_SECURE=false`，生产使用 HTTPS 和安全 Cookie。没有模型凭证时社区仍可使用，问答明确提示未配置，只展示匹配到的原文。完整部署说明见 [运维手册](docs/operations.md)。

## 系统设计

| 目录 | 职责 |
| --- | --- |
| `src/main/java/me/daoge/hub` | Java 21、Spring Boot、Spring AI、MyBatis 后端 |
| `src/main/resources` | MySQL 表结构、Redis Lua 脚本、示例文章和应用配置 |
| `web/src` | Vue 3、TypeScript、Vue Router、Vite 构建的三个用户界面 |
| `web/public/art` | 项目自带的 SVG 文章插画 |
| `deploy` | Compose 配套初始化、Caddy 入口、向量服务、备份和恢复脚本 |
| `scripts` | 业务集成、Redis 投影、并发读取测试 |

### 关注、互动和可靠性

MySQL 保存当前事实。关注表以读者和作者为主键，点赞收藏明细以文章、用户和操作类型为主键。每个请求表达目标状态，事务内锁定当前记录。只有实际变化才增加版本并写入 Outbox。提交成功后，调用者即可看到新状态。计数允许短暂滞后。

Canal 读取 ROW binlog，将 `hub.outbox` 的新增记录推送到 Kafka 的 `hub.changes`。消费者先锁定未完成事件。关注关系按版本更新粉丝表，按新旧差值修改双向计数。只有消费者回填计数缓存，避免读请求把旧值写回。超过 30 秒未完成的事件由补偿任务重新投递，最终根据事件完成标记和关系版本去重。

消费者将同一批互动按文章分组，使用 [project.lua](src/main/resources/project.lua) 原子比较版本、执行 SETBIT 并聚合实际变化。每 8192 个用户共享一个位图分片。每篇文章的计数为 12 个字节，前四字节为 `GH01`，随后依次为两个大端 32 位无符号整数，分别表示点赞数和收藏数。读到缺失、错误类型、错误长度或签名的计数时，按登记的分片执行 BITCOUNT。位图或版本记录缺失时通过 MySQL 明细恢复。重复消息、计数重建和撤销乱序的测试见 [投影测试](scripts/projection-test.sh)。

### 首页与推广治理

Caffeine 缓存公共页并合并 JVM 内同键加载。Redis 分开缓存页面 ID 和带修订号的卡片，分别使用带随机偏移的过期时间。文章发布、撤回、复核或停用用户时递增页面版本。个人状态、操作按钮和干货模式偏好在读取后叠加，关注与收藏列表单独查询。浏览器按账号保存过滤偏好。

风险规则见 [Governance.java](src/main/java/me/daoge/hub/Governance.java)。系统综合推广参数、营销用语、同作者近期重复内容、发布频率和读者举报。普通外链本身不加分，达到 60 分的文章默认折叠，已复核的人工决定优先。用户可以单篇展开。规则可能误判，不能保证识别所有隐性推广。

### 文章检索和问答

已发布正文先进入 MySQL，持久任务再更新 Elasticsearch 全文与向量索引。Markdown 标题划分段落，片内上限 560 个 UTF-16 代码单元，相邻片重叠 80。标题、正文、切片策略和向量模型配置决定是否重复索引。检索时限定文章 ID 与当前指纹，生成前和返回引文前再次检查可见性和修订号。旧稿和撤回文章不能作为当前回答的依据。

Spring AI 通过两个独立的 OpenAI 兼容端点调用向量和对话模型。SSE 先报告检索进度，再按带证据的条目返回。后端逐条检查引用编号和原文子串，缺乏证据时返回提示。引用可核对，模型对原文的归纳仍可能有误。

![问答引用定位](docs/qa.png)

## 本地开发与检查

```sh
# 在 JDK 21 和 Node.js 24 下运行
./gradlew test bootJar
cd web
npm ci
npm run build
npm run dev
```

Vite 将 `/api` 转发给本机 18630 的 Compose 服务。后端产物在 `build/libs/hub.jar`，前端产物在 `web/dist`。Compose 使用只读挂载。替换 JAR 后重新创建 app 容器，首次部署前先构建网页。测试用法与线上边界见 [验收记录](docs/verification.md)。
