# 干货铺 HTTP 接口

前缀为 `/api`。JSON 使用 UTF-8。写请求携带 `X-Hub: web` 和 `Content-Type: application/json`。登录成功返回 HttpOnly 的 `sid` Cookie，服务端只存令牌摘要。常见错误使用 `{"message":"提示"}`，未登录 401，权限不足 403，不可见文章 404，重复账号 409，达到请求限额 429。

## 身份与作者

| 方法 | 路径 | 请求或结果 |
| --- | --- | --- |
| GET | `/health` | status、chat、embedding。后两者表示已配置，还需用实际请求验证上游 |
| POST | `/register` | username、name、password。账号 3–28 位字母数字或下划线，密码至少 8 位、最多 72 字节 |
| POST | `/login` | username、password。建立 14 天会话 |
| POST | `/logout` | 当前会话失效 |
| GET | `/me` | 当前用户和角色，未登录时返回空对象 |
| POST | `/profile` | 登录后提交 name、bio |
| GET | `/users/{id}` | 主页、文章数、followers、following、followed，缺少统计字段时按 0 展示 |
| GET | `/users/{id}/relations?type=fans` | 粉丝列表。type=following 返回关注列表，最多 200 条 |
| PUT | `/users/{id}/follow` | `{"active":true}` 关注，false 取消 |

## 文章、搜索与收藏

| 方法 | 路径 | 请求或结果 |
| --- | --- | --- |
| GET | `/feed` | tab 为 recommend、latest、hot、following、saved。支持 topic、q、author 和从 1 开始的 page。每页 10 条，返回 items 和 more |
| GET | `/articles/{id}` | 正文及当前用户状态。作者加 edit=true 可取编辑数据且不计阅读 |
| POST | `/articles` | 新建或更新。更新时附带 id 和 revision，版本冲突需重新加载。响应含 id、revision、risk、reason |
| DELETE | `/articles/{id}` | 作者将已发布文章撤回草稿箱 |
| GET | `/studio` | 当前作者的文章与统计 |
| PUT | `/articles/{id}/like` | `{"active":true}` 点赞，false 取消。响应含 active 和 version |
| PUT | `/articles/{id}/save` | 与点赞相同，操作收藏 |
| POST | `/articles/{id}/feedback` | reason 为 2–220 字，客户端区分“误判 · ”和“推广 · ” |
| POST | `/articles/{id}/ask` | 登录后提交 question，最长 350 字。使用 fetch 读取事件流 |

创建文章的最小示例。status 使用 DRAFT 或 LIVE。可用封面为 desk、code、mountain、book、shape、coffee。

```json
{
  "title": "一周读书实验",
  "body": "## 方法\n每天在通勤路上读十五分钟，回家写下一条问题。\n\n## 结果\n一周留下了五张卡片。",
  "topic": "学习",
  "cover": "book",
  "status": "LIVE"
}
```

## 问答事件

```text
event:progress
data:{"message":"正在核对文章中的相关段落…"}

event:evidence
data:{"answer":"作者一周留下了五张卡片。","quote":"一周留下了五张卡片。","section":2,"title":"结果"}
```

section 为 1 起算的 Markdown 标题序号，首个标题前为 0。流结束表示回答完成。`notice` 可包含 message 和 refs，说明原文缺失依据、索引正在更新或云端失败。refs 只表示原文匹配，不能当作模型生成的答案。

## 后台

仅 ADMIN 可调用。`GET /admin` 返回用户、文章、待复核原因、近期处理记录、统计和运行指标。页面命中、加载、CDC 和补发数为当前 JVM 启动以来的观测值。单次最多取 500 位用户、500 篇非草稿文章、80 条处理记录。

`POST /admin/{id}` 使用 `{"action":"ALLOW","note":"已核对原文，恢复展示"}`。ALLOW、FOLD、BLOCK 的目标为文章，分别表示恢复展示、折叠和下架。ENABLE、DISABLE 的目标为普通用户，停用时撤销其会话。note 需填写 2–220 字处理理由。
