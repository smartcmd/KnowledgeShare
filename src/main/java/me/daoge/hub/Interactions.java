package me.daoge.hub;

import static me.daoge.hub.Hub.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Interactions {
  final Db db;
  final Auth auth;
  final StringRedisTemplate redis;

  Interactions(Db db, Auth auth, StringRedisTemplate redis) {
    this.db = db;
    this.auth = auth;
    this.redis = redis;
  }

  @PutMapping("/articles/{id}/{kind:like|save}")
  @Transactional
  public Map<String, Object> set(
      @PathVariable long id,
      @PathVariable String kind,
      @CookieValue(defaultValue = "") String sid,
      @RequestBody Map<String, Boolean> form) {
    long uid = auth.require(sid);
    int value = Boolean.TRUE.equals(form.get("active")) ? 1 : 0;
    check(
        db.num(
                "SELECT count(*) FROM articles a JOIN users u ON a.uid=u.id WHERE a.id=? AND"
                    + " status='LIVE' AND u.active=1",
                id)
            == 1,
        "文章不可见");
    db.exec(
        "INSERT INTO actions(aid,uid,kind,active,ver) VALUES(?,?,?,0,0) ON DUPLICATE KEY UPDATE"
            + " ver=ver",
        id,
        uid,
        kind);
    var row =
        db.one(
            "SELECT active,ver FROM actions WHERE aid=? AND uid=? AND kind=? FOR UPDATE",
            id,
            uid,
            kind);
    long ver = n(row, "ver");
    if (n(row, "active") != value) {
      db.exec(
          "UPDATE actions SET active=?,ver=ver+1,updated=NOW(3) WHERE aid=? AND uid=? AND kind=?",
          value,
          id,
          uid,
          kind);
      emit(kind, id, uid, value, ++ver);
    }
    return map("active", value == 1, "version", ver);
  }

  @PutMapping("/users/{id}/follow")
  @Transactional
  public Map<String, Object> follow(
      @PathVariable long id,
      @CookieValue(defaultValue = "") String sid,
      @RequestBody Map<String, Boolean> form) {
    long uid = auth.require(sid);
    int value = Boolean.TRUE.equals(form.get("active")) ? 1 : 0;
    check(
        uid != id && db.num("SELECT count(*) FROM users WHERE id=? AND active=1", id) > 0,
        "无法关注该用户");
    db.exec("INSERT INTO follows VALUES(?,?,0,0) ON DUPLICATE KEY UPDATE ver=ver", uid, id);
    var row = db.one("SELECT active,ver FROM follows WHERE uid=? AND author=? FOR UPDATE", uid, id);
    if (n(row, "active") != value) {
      db.exec("UPDATE follows SET active=?,ver=ver+1 WHERE uid=? AND author=?", value, uid, id);
      emit("follow", id, uid, value, n(row, "ver") + 1);
    }
    return map("active", value == 1);
  }

  void emit(String kind, long id, long uid, int value, long ver) {
    db.exec(
        "INSERT INTO outbox(kind,subject,uid,active,ver) VALUES(?,?,?,?,?)",
        kind,
        id,
        uid,
        value,
        ver);
  }

  static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>();

  static {
    SCRIPT.setLocation(new ClassPathResource("project.lua"));
    SCRIPT.setResultType(List.class);
  }

  static String root(long aid) {
    return "hub:{" + aid + "}:";
  }

  private List<?> apply(long id, String mode, List<Map<String, Object>> changes) {
    var args = new ArrayList<String>();
    args.add(mode);
    for (var event : changes)
      for (String key : List.of("uid", "kind", "ver", "active")) args.add(str(event, key));
    return redis.execute(SCRIPT, List.of(root(id)), args.toArray());
  }

  // Serialise cold hydration with the consumer on our single app node.
  private final Object[] locks =
      java.util.stream.IntStream.range(0, 64).mapToObj(i -> new Object()).toArray();

  List<?> project(long id, List<Map<String, Object>> changes) {
    synchronized (locks[(int) (id & 63)]) {
      var counts = apply(id, "apply", changes);
      if (((Number) counts.getFirst()).longValue() >= 0) return counts;
      return apply(id, "reset", db.rows("SELECT uid,kind,ver,active FROM actions WHERE aid=?", id));
    }
  }

  void decorate(Map<String, Object> item, long uid) {
    long id = n(item, "id");
    try {
      var counts = project(id, List.of());
      item.put("likes", counts.get(0));
      item.put("saves", counts.get(1));
    } catch (Exception unavailable) {
      item.putAll(
          db.one(
              "SELECT COALESCE(SUM(kind='like'),0) likes,COALESCE(SUM(kind='save'),0) saves FROM"
                  + " actions WHERE aid=? AND active=1",
              id));
    }
    if (uid > 0) personal(List.of(item), uid);
  }

  // Read pending writes from MySQL so a reload immediately after a click is consistent.
  // The consumer commits done only after the Lua projection has succeeded.
  void personal(List<Map<String, Object>> items, long uid) {
    if (uid == 0 || items.isEmpty()) return;
    if (db.num(
            "SELECT COUNT(*) FROM outbox WHERE done IS NULL AND uid=? AND kind IN"
                + " ('like','save')",
            uid)
        == 0) {
      try {
        for (var item : items) {
          String key = root(n(item, "id"));
          if (!Boolean.TRUE.equals(redis.opsForHash().hasKey(key + "versions", "ready")))
            throw new IllegalStateException();
          item.put(
              "liked",
              Boolean.TRUE.equals(
                  redis.opsForValue().getBit(key + "like:" + uid / 8192, uid % 8192)));
          item.put(
              "saved",
              Boolean.TRUE.equals(
                  redis.opsForValue().getBit(key + "save:" + uid / 8192, uid % 8192)));
        }
        return;
      } catch (Exception ignored) {
        /* use the durable state during cache recovery */
      }
    }
    for (var item : items) {
      item.remove("liked");
      item.remove("saved");
      for (var action :
          db.rows(
              "SELECT kind FROM actions WHERE aid=? AND uid=? AND active=1", item.get("id"), uid))
        item.put("like".equals(action.get("kind")) ? "liked" : "saved", true);
    }
  }

  Map<String, Object> totals(long id) {
    String key = "hub:totals:" + id;
    try {
      String s = redis.opsForValue().get(key);
      if (s != null) return obj(s);
    } catch (Exception ignored) {
    }
    return db.one("SELECT followers,following FROM totals WHERE uid=?", id);
  }

  // Only the ordered consumer populates the cache. A concurrent cold read must not
  // republish an older count after a newer event has already been committed.
  void refreshTotals(long id) {
    var fresh = db.one("SELECT followers,following FROM totals WHERE uid=?", id);
    try {
      redis.opsForValue().set("hub:totals:" + id, json(fresh), java.time.Duration.ofSeconds(20));
    } catch (Exception ignored) {
    }
  }
}

@Service
class Projector {
  final Db db;
  final Interactions actions;
  final TransactionTemplate tx;
  final KafkaTemplate<String, String> kafka;
  final AtomicLong received = new AtomicLong(), rescued = new AtomicLong();

  Projector(
      Db db, Interactions actions, TransactionTemplate tx, KafkaTemplate<String, String> kafka) {
    this.db = db;
    this.actions = actions;
    this.tx = tx;
    this.kafka = kafka;
  }

  @KafkaListener(topics = "hub.changes")
  void events(List<String> batch) {
    Set<Long> ids = new TreeSet<>();
    for (String line : batch) {
      if (line == null) continue;
      var msg = obj(line);
      if (msg.containsKey("repair")) {
        ids.add(n(msg, "repair"));
        continue;
      }
      if (!"outbox".equals(msg.get("table")) || !"INSERT".equals(msg.get("type"))) continue;
      for (var v : JSON.valueToTree(msg.get("data"))) {
        ids.add(v.get("id").asLong());
        received.incrementAndGet();
      }
    }
    if (ids.isEmpty()) return;
    var invalid = new HashSet<Long>();
    tx.executeWithoutResult(
        t -> {
          var groups = new HashMap<Long, List<Map<String, Object>>>();
          for (long id : ids) {
            var row = db.one("SELECT * FROM outbox WHERE id=? AND done IS NULL FOR UPDATE", id);
            if (row.isEmpty()) continue;
            long subject = n(row, "subject"), uid = n(row, "uid");
            if ("follow".equals(row.get("kind"))) {
              updateFans(subject, uid, n(row, "active"), n(row, "ver"));
              invalid.add(subject);
              invalid.add(uid);
            } else groups.computeIfAbsent(subject, k -> new ArrayList<>()).add(row);
            db.exec("UPDATE outbox SET done=NOW(3) WHERE id=?", id);
          }
          groups.forEach(actions::project);
        });
    invalid.forEach(actions::refreshTotals);
  }

  void updateFans(long author, long uid, long state, long ver) {
    var old =
        db.one("SELECT active,ver FROM fans WHERE author=? AND uid=? FOR UPDATE", author, uid);
    if (n(old, "ver") >= ver) return;
    long diff = state - n(old, "active");
    db.exec(
        "INSERT INTO fans VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE active=?,ver=?",
        author,
        uid,
        state,
        ver,
        state,
        ver);
    db.exec(
        "INSERT INTO totals(uid,followers) VALUES(?,?) ON DUPLICATE KEY UPDATE"
            + " followers=followers+?",
        author,
        diff,
        diff);
    db.exec(
        "INSERT INTO totals(uid,following) VALUES(?,?) ON DUPLICATE KEY UPDATE"
            + " following=following+?",
        uid,
        diff,
        diff);
  }

  @Scheduled(fixedDelay = 30000, initialDelay = 15000)
  void retry() {
    for (var row :
        db.rows(
            "SELECT id FROM outbox WHERE done IS NULL AND created<NOW()-INTERVAL 30 SECOND ORDER BY"
                + " id LIMIT 256")) {
      kafka.send("hub.changes", json(map("repair", row.get("id"))));
      rescued.incrementAndGet();
    }
  }
}
