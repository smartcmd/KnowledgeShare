package me.daoge.hub;

import static me.daoge.hub.Hub.*;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
class Community {
  final Db db;
  final Auth auth;
  final Interactions actions;
  final Feed feed;
  final Projector events;

  Community(Db db, Auth auth, Interactions actions, Feed feed, Projector events) {
    this.db = db;
    this.auth = auth;
    this.actions = actions;
    this.feed = feed;
    this.events = events;
  }

  @GetMapping("/feed")
  Map<String, Object> list(
      @CookieValue(defaultValue = "") String sid,
      @RequestParam(defaultValue = "recommend") String tab,
      @RequestParam(defaultValue = "") String topic,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "0") long author,
      @RequestParam(defaultValue = "1") int page) {
    return feed.list(n(auth.user(sid), "id"), tab, topic, q.strip(), author, page);
  }

  @GetMapping("/users/{id}")
  Map<String, Object> profile(@PathVariable long id, @CookieValue(defaultValue = "") String sid) {
    var u = db.one("SELECT id,name,bio FROM users WHERE id=? AND active=1", id);
    check(!u.isEmpty(), "用户不存在");
    u.putAll(actions.totals(id));
    u.put(
        "followed",
        db.num("SELECT active FROM follows WHERE uid=? AND author=?", n(auth.user(sid), "id"), id)
            > 0);
    u.put("articles", db.num("SELECT count(*) FROM articles WHERE uid=? AND status='LIVE'", id));
    return u;
  }

  @GetMapping("/users/{id}/relations")
  List<?> relations(@PathVariable long id, @RequestParam String type) {
    return db.rows(
        "SELECT u.id,u.name,u.bio FROM users u JOIN "
            + ("fans".equals(type)
                ? "fans r ON u.id=r.uid WHERE r.author=?"
                : "follows r ON u.id=r.author WHERE r.uid=?")
            + " AND r.active=1 AND u.active=1 ORDER BY u.id DESC LIMIT 200",
        id);
  }

  @GetMapping("/articles/{id}")
  Map<String, Object> article(
      @PathVariable long id,
      @CookieValue(defaultValue = "") String sid,
      @RequestParam(defaultValue = "false") boolean edit) {
    var u = auth.user(sid);
    long uid = n(u, "id");
    var row =
        db.one(
            "SELECT "
                + Feed.CARD
                + ",a.body,a.status,u.active FROM articles a JOIN users u ON a.uid=u.id WHERE"
                + " a.id=?",
            id);
    boolean visible = "LIVE".equals(row.get("status")) && n(row, "active") == 1;
    if (row.isEmpty() || (!visible && uid != n(row, "uid") && !"ADMIN".equals(u.get("role"))))
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "文章不存在或已撤回");
    if (edit) check(n(row, "uid") == uid, "仅作者可编辑");
    if (visible && !edit) db.exec("UPDATE articles SET views=views+1 WHERE id=?", id);
    actions.decorate(row, uid);
    row.put(
        "followed",
        db.num("SELECT active FROM follows WHERE uid=? AND author=?", uid, n(row, "uid")) > 0);
    return row;
  }

  @PostMapping("/articles")
  @Transactional
  public Map<String, Object> write(
      @CookieValue(defaultValue = "") String sid, @RequestBody Map<String, Object> f) {
    long uid = auth.require(sid), id = n(f, "id");
    boolean live = "LIVE".equals(f.get("status"));
    String title = text(f, "title", 1, 100),
        body = text(f, "body", live ? 15 : 0, 45000),
        topic = text(f, "topic", 1, 24),
        cover = text(f, "cover", 1, 20);
    check(cover.matches("[a-z0-9-]+"), "封面无效");
    var old =
        id == 0 ? map() : db.one("SELECT * FROM articles WHERE id=? AND uid=? FOR UPDATE", id, uid);
    check(id == 0 || !old.isEmpty(), "仅作者可编辑");
    check(!"BLOCK".equals(old.get("status")), "此文章已被管理员下架");
    if (id != 0) check(n(old, "revision") == n(f, "revision"), "文章已更新，请重新打开编辑器");
    var previous =
        db.rows(
            "SELECT body FROM articles WHERE uid=? AND status='LIVE' AND id<>? ORDER BY published"
                + " DESC LIMIT 20",
            uid,
            id);
    int recent =
        (int)
            db.num(
                "SELECT COUNT(*) FROM articles WHERE uid=? AND published>NOW()-INTERVAL 10 MINUTE",
                uid);
    check(!live || id != 0 || recent < 12, "短时间内发布过多，请稍后再试");
    var review = Governance.assess(body, previous, recent, 0);
    String fp = hash(title + "\n" + body),
        summary = Governance.excerpt(body),
        status = live ? "LIVE" : "DRAFT";
    boolean unchanged = fp.equals(old.get("fingerprint"));
    if (id == 0) {
      id =
          db.insert(
              "INSERT INTO"
                  + " articles(uid,title,body,summary,topic,cover,status,risk,reason,fingerprint,published)"
                  + " VALUES(?,?,?,?,?,?,?,?,?,?,IF(?='LIVE',NOW(3),NULL))",
              uid,
              title,
              body,
              summary,
              topic,
              cover,
              status,
              review.risk(),
              review.reason(),
              fp,
              status);
    } else {
      db.exec(
          "UPDATE articles SET"
              + " title=?,body=?,summary=?,topic=?,cover=?,status=?,risk=?,reason=?,fingerprint=?,decision=?,revision=revision+1,updated=NOW(3),published=IF(?='LIVE',COALESCE(published,NOW(3)),published)"
              + " WHERE id=?",
          title,
          body,
          summary,
          topic,
          cover,
          status,
          review.risk(),
          review.reason(),
          fp,
          unchanged ? old.get("decision") : "AUTO",
          status,
          id);
      db.exec("UPDATE feedback SET resolved=1 WHERE aid=?", id);
    }
    queue(id);
    return map(
        "id",
        id,
        "revision",
        n(old, "revision") + 1,
        "risk",
        review.risk(),
        "reason",
        review.reason());
  }

  void queue(long id) {
    db.exec(
        "INSERT INTO jobs(aid,rev) SELECT id,revision FROM articles WHERE id=? ON DUPLICATE KEY"
            + " UPDATE rev=VALUES(rev),tries=0,due=NOW(),step='text'",
        id);
    feed.bump();
  }

  @DeleteMapping("/articles/{id}")
  @Transactional
  public void withdraw(@CookieValue(defaultValue = "") String sid, @PathVariable long id) {
    check(
        db.exec(
                "UPDATE articles SET status='DRAFT',revision=revision+1 WHERE id=? AND uid=? AND"
                    + " status='LIVE'",
                id,
                auth.require(sid))
            == 1,
        "无法撤回");
    queue(id);
  }

  @GetMapping("/studio")
  Map<String, Object> studio(@CookieValue(defaultValue = "") String sid) {
    long uid = auth.require(sid);
    var rows =
        db.rows(
            "SELECT"
                + " id,title,topic,status,cover,views,revision,risk,decision,UNIX_TIMESTAMP(updated)"
                + " updated FROM articles WHERE uid=? ORDER BY updated DESC",
            uid);
    rows.forEach(a -> actions.decorate(a, 0));
    return map("items", rows, "stats", actions.totals(uid));
  }

  @PostMapping("/articles/{id}/feedback")
  @Transactional
  public void feedback(
      @CookieValue(defaultValue = "") String sid,
      @PathVariable long id,
      @RequestBody Map<String, String> f) {
    long uid = auth.require(sid);
    var a = db.one("SELECT * FROM articles WHERE id=? AND status='LIVE' FOR UPDATE", id);
    check(!a.isEmpty(), "文章已撤回");
    String reason = text(f, "reason", 2, 220);
    db.exec(
        "INSERT INTO feedback(aid,uid,reason,rev) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE"
            + " reason=?,resolved=0",
        id,
        uid,
        reason,
        n(a, "revision"),
        reason);
    long reports =
        db.num(
            "SELECT COUNT(DISTINCT uid) FROM feedback WHERE aid=? AND resolved=0 AND reason LIKE"
                + " '推广%'",
            id);
    if (reports >= 3 && "AUTO".equals(a.get("decision"))) {
      db.exec(
          "UPDATE articles SET risk=GREATEST(risk,65),reason='多名读者举报推广',revision=revision+1 WHERE"
              + " id=? AND risk<60",
          id);
      queue(id);
    }
  }

  @GetMapping("/admin")
  Map<String, Object> admin(@CookieValue(defaultValue = "") String sid) {
    auth.admin(sid);
    return map(
        "users",
        db.rows("SELECT id,username,name,role,active FROM users ORDER BY id DESC LIMIT 500"),
        "articles",
        db.rows(
            "SELECT a.id,a.title,a.risk,a.reason,a.status,a.decision,u.name author, (SELECT"
                + " GROUP_CONCAT(reason SEPARATOR ' / ') FROM feedback f WHERE f.aid=a.id AND"
                + " resolved=0) reports FROM articles a JOIN users u ON a.uid=u.id WHERE"
                + " a.status<>'DRAFT' ORDER BY reports IS NOT NULL DESC,a.decision='AUTO'"
                + " DESC,a.risk DESC,a.id DESC LIMIT 500"),
        "audit",
        db.rows("SELECT *,UNIX_TIMESTAMP(created) ts FROM audits ORDER BY id DESC LIMIT 80"),
        "stats",
        db.one(
            "SELECT (SELECT COUNT(*) FROM users) users,COUNT(*) articles,COALESCE(SUM(views),0)"
                + " views,(SELECT COUNT(*) FROM feedback WHERE resolved=0) pending,(SELECT COUNT(*)"
                + " FROM jobs) jobs,(SELECT COUNT(*) FROM outbox WHERE done IS NULL) backlog FROM"
                + " articles WHERE status='LIVE'"),
        "cdc",
        events.received.get(),
        "repairs",
        events.rescued.get(),
        "loads",
        feed.loads.get(),
        "hits",
        feed.pages.stats().hitCount());
  }

  @PostMapping("/admin/{id}")
  @Transactional
  public void review(
      @CookieValue(defaultValue = "") String sid,
      @PathVariable long id,
      @RequestBody Map<String, String> f) {
    long actor = auth.admin(sid);
    String op = str(f, "action"), note = text(f, "note", 2, 220);
    if (Set.of("ENABLE", "DISABLE").contains(op)) {
      check(
          db.exec(
                  "UPDATE users SET active=? WHERE id=? AND role='USER'",
                  "ENABLE".equals(op) ? 1 : 0,
                  id)
              > 0,
          "用户无法修改");
      db.exec("DELETE FROM sessions WHERE uid=?", id);
      feed.bump();
    } else {
      check(Set.of("ALLOW", "FOLD", "BLOCK").contains(op), "审核操作无效");
      check(
          db.exec(
                  "UPDATE articles SET status=?,decision=?,revision=revision+1 WHERE id=? AND"
                      + " status<>'DRAFT'",
                  "BLOCK".equals(op) ? "BLOCK" : "LIVE",
                  op,
                  id)
              > 0,
          "文章不可用");
      db.exec("UPDATE feedback SET resolved=1 WHERE aid=?", id);
      queue(id);
    }
    db.exec("INSERT INTO audits(admin,target,action,note) VALUES(?,?,?,?)", actor, id, op, note);
  }
}
