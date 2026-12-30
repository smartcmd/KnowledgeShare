# 部署、模型与恢复

## 当前实例

服务目录为 `/opt/ganhuopu`。[干货铺](https://sing.daoge.me/) 和 [管理后台](https://sing.daoge.me/#/admin) 使用主域名的 HTTPS 入口。原临时域名通过 302 跳转，旧文章链接会保留文章编号。首次切换域名需要重新登录。

[远程桌面](https://sing.daoge.me/vnc.html?autoconnect=true&resize=remote) 仍由原有的 HTTP Basic 认证保护。[社区路由片段](../deploy/ganhuopu-route.caddy) 仅将首页、指定静态资源和 API 转发至 `127.0.0.1:18630`，并剥离传入的 Authorization。其他路径由保留认证的后备 handle 处理，转给桌面服务前会移除 Authorization 和 Cookie。两个服务共享浏览器同源环境。若需要浏览器级隔离，请为远程桌面准备独立域名。

本次切换前的配置备份为 `/opt/ganhuopu/backups/Caddyfile.before-sing`。共享域名时保留原认证块和后备路由，勿用独立站点模板覆盖整份配置。

```sh
cd /opt/ganhuopu
docker compose ps
docker compose logs --tail 60 app
docker stats --no-stream
curl -fsS http://127.0.0.1:18630/api/health
caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
```

HTTP 健康检查验证数据库连通性及模型配置存在性。模型调用需要真实提问另行核验。后台的待处理事件、索引队列和补发次数可帮助判断消息与索引是否积压。不要把 `docker inspect`、完整的 `docker compose config` 输出或环境文件贴入工单，它们可能包含密钥。

## 全新安装

1. 准备 Docker Engine、Compose v2、OpenSSL、Bash、curl 和可用的 80/443 入口。当前实例为 Ubuntu x86_64，4 vCPU、约 8 GiB 内存。检查 `vm.max_map_count`、磁盘余量和内存使用，当前实例的值为 1048576。
2. 将源码放在项目目录，执行 `sh deploy/init.sh`。生成的 `.env` 保存 MySQL 和 Canal 密码。`.env.app` 保存管理员初始密码和模型配置。切勿提交这两个文件。
3. 按下表调整 `.env.app`。若用内网向量服务，将 `COMPOSE_PROFILES=internal-embedding` 加入 `.env`。纯本地 HTTP 需要 `COOKIE_SECURE=false`。
4. 运行 `bash deploy/build.sh`。脚本在容器内使用 Gradle、JDK 21 和 Node 24 运行测试并构建。前端静态文件由 Spring Boot 提供，MySQL 首次启动时创建专用复制账号。数据库结构在应用启动时检查。
5. 全新独立域名可用 [站点模板](../deploy/Caddyfile)，替换 `{$HUB_DOMAIN}` 并合并到 Caddy 配置，执行 `caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile`，成功后再执行 `systemctl reload caddy`。保持应用端口只绑定回环地址。Redis、Kafka、MySQL、Canal、Elasticsearch 和向量服务只在 Compose 内网通信。
6. 在空数据库第一次启动后，用 `admin` 和初始密码登录，核验创作、检索、问答和审核。修改 `ADMIN_PASSWORD` 不会重设已有账号。

## 模型连接

| 变量 | 线上选择与说明 |
| --- | --- |
| `CHAT_URL` | `https://tokenflux.com/v1` |
| `CHAT_MODEL` | `gpt-6.1-terra` |
| `CHAT_KEY` | 仅配置在服务端的项目密钥 |
| `EMBED_URL` | `http://embed:8010/v1`，服务器内网 OpenAI 兼容 API |
| `EMBED_MODEL` | `bge-small-zh-v1.5` |
| `EMBED_KEY` | 内网服务使用非空占位值 `internal`，不复用对话密钥 |
| `ASK_USER_LIMIT`、`ASK_SITE_LIMIT` | 默认每个账号 30 次、全站 300 次，按本进程首次调用起 24 小时计，重启后重置。另限同时 5 路生成。需要硬性费用上限时在模型供应商侧设置 |

关联 TokenFlux 账号的模型列表未提供向量模型。因此部署在同一云主机的独立 CPU 服务使用 [量化 BGE 中文模型](https://huggingface.co/Xenova/bge-small-zh-v1.5/tree/75c43b069aac4d136ba6bc1122f995fedcfd2781)，固定模型版本，使用 CLS 向量及 L2 归一化。对话 API 收到问题和当前文章的命中片段。向量化留在服务器内网，无需个人电脑在线。

更换任何一组凭证后，在服务器目录执行 `docker compose up -d --no-deps --force-recreate app`。若改用外部向量服务，更新对应三个参数并移除内部服务 profile。变更向量 URL 或模型名后会创建新索引并重排任务，核验完毕后再处理旧索引。密钥轮换时先配置新密钥并实测，再撤销旧密钥。

## 备份与回滚

- `bash deploy/backup.sh` 在 `backups` 下生成 MySQL 一致性逻辑备份，排除会话表。线上已启用 `ganhuopu-backup.timer`，每天服务器当地时间 03:25 起五分钟内运行。查看 `systemctl list-timers ganhuopu-backup.timer` 和 `journalctl -u ganhuopu-backup.service`。当前定时备份保存在本机，需按数据量安排保留与异机归档，定期检查容量。
- `bash deploy/verify-backup.sh backups/文件名.sql.gz` 在无网络的临时 MySQL 容器中导入备份并检查表，完成后移除该容器。脚本针对小型数据，数据目录的临时内存盘为 550 MiB。备份包含密码摘要与内容，应限制访问权限。
- 实际灾备恢复时使用新的隔离部署与空卷，先启动 MySQL，将备份导入 `hub`，禁用示例数据后再启动其余服务。不要复用旧的 Canal 位点、Kafka 队列或 Redis 状态。应用会补齐会话表、重建缺失索引并按需从明细恢复位图。先核验文章数、用户关系、问答和外部入口，再切换流量。
- 更新前先备份数据库、原 JAR、前端产物及 Caddy 配置。`deploy/build.sh` 会保存前一版 JAR 和已有的网页产物。在数据库兼容的情况下，回滚时先将旧 JAR 复制为候选文件，再改名替换 `build/libs/hub.jar`，解包对应网页备份，重新创建应用容器。不要使用 `docker compose down -v` 重启线上服务。
- 当前为单机部署，主机停机时全站不可用。中间件没有跨机副本，备份不能替代高可用。
