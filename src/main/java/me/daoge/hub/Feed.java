package me.daoge.hub;

import static me.daoge.hub.Hub.*;

import com.github.benmanes.caffeine.cache.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
class Feed {
  static final String CARD =
      "a.id,a.uid,a.title,a.summary,a.cover,a.topic,a.risk,a.reason,a.decision,a.views,a.revision,"
          + "UNIX_TIMESTAMP(a.published) published,u.name AS author,u.bio";
  static final String LIVE =
      " FROM articles a JOIN users u ON a.uid=u.id WHERE a.status='LIVE' AND u.active=1 ";

  record Page(List<Map<String, Object>> rows, boolean more) {}

  final Cache<String, Page> pages =
      Caffeine.newBuilder()
          .maximumSize(300)
          .expireAfter(Expiry.creating((String k, Page p) -> Duration.ofSeconds(jitter(20))))
          .recordStats()
          .build();
  final Db db;
  final StringRedisTemplate redis;
  final Interactions actions;
  final Search search;
  final AtomicLong loads = new AtomicLong();

  Feed(Db db, StringRedisTemplate redis, Interactions actions, Search search) {
    this.db = db;
    this.redis = redis;
    this.actions = actions;
    this.search = search;
  }

  static long jitter(int base) {
    return base + ThreadLocalRandom.current().nextInt(1, base / 3 + 1);
  }

  void bump() {
    db.exec("UPDATE meta SET v=v+1 WHERE k='feed'");
  }

  long epoch() {
    return db.num("SELECT v FROM meta WHERE k='feed'");
  }

  Map<String, Object> list(long uid, String tab, String topic, String q, long author, int page) {
    check(page >= 1 && page <= 500 && q.length() <= 80 && topic.length() <= 30, "筛选条件不正确");
    int offset = (page - 1) * 10;
    boolean personal = tab.equals("following") || tab.equals("saved");
    if (personal) check(uid > 0, "请先登录");
    Page data;
    if (personal || !q.isBlank() || author > 0) {
      String sql = "SELECT " + CARD + LIVE;
      List<Object> args = new ArrayList<>();
      String order = " ORDER BY a.published DESC,a.id DESC";
      if (tab.equals("following")) {
        sql +=
            " AND EXISTS(SELECT 1 FROM follows f WHERE f.uid=? AND f.author=a.uid AND f.active=1)";
        args.add(uid);
      }
      if (tab.equals("saved")) {
        sql +=
            " AND EXISTS(SELECT 1 FROM actions s WHERE s.aid=a.id AND s.uid=? AND s.kind='save' AND"
                + " s.active=1)";
        args.add(uid);
        order =
            " ORDER BY (SELECT s.updated FROM actions s WHERE s.aid=a.id AND s.uid=? AND"
                + " s.kind='save') DESC,a.id DESC";
      }
      if (author > 0) {
        sql += " AND a.uid=?";
        args.add(author);
      }
      if (!topic.isBlank()) {
        sql += " AND a.topic=?";
        args.add(topic);
      }
      if (!q.isBlank()) {
        var ids = search.find(q);
        sql += " AND (LOCATE(?,a.title)>0 OR LOCATE(?,a.body)>0 OR LOCATE(?,u.name)>0";
        args.add(q);
        args.add(q);
        args.add(q);
        if (!ids.isEmpty()) {
          sql += " OR a.id IN (" + String.join(",", Collections.nCopies(ids.size(), "?")) + ")";
          args.addAll(ids);
        }
        sql += ")";
      }
      if (tab.equals("saved")) args.add(uid);
      args.add(offset);
      var rows = db.rows(sql + order + " LIMIT 11 OFFSET ?", args.toArray());
      data = new Page(rows, rows.size() > 10);
    } else {
      boolean hot = "hot".equals(tab), latest = "latest".equals(tab);
      for (int attempt = 0; ; attempt++) {
        long v = epoch();
        String key = "hub:page:" + v + ":" + hot + ":" + latest + ":" + hash(topic) + ":" + page;
        data = pages.get(key, k -> load(k, topic, hot, latest, offset));
        if (epoch() == v) break;
        if (attempt >= 2) throw new IllegalArgumentException("首页正在更新");
      }
    }
    List<Map<String, Object>> result = new ArrayList<>();
    for (var item : data.rows().stream().limit(10).toList()) {
      var copy = new LinkedHashMap<>(item);
      actions.decorate(copy, 0);
      result.add(copy);
    }
    actions.personal(result, uid);
    return map("items", result, "more", data.more());
  }

  Page load(String key, String topic, boolean hot, boolean latest, int offset) {
    loads.incrementAndGet();
    String s = null;
    try {
      s = redis.opsForValue().get(key);
    } catch (Exception ignored) {
    }
    List<String> refs = new ArrayList<>();
    if (s != null) {
      if (!s.isEmpty()) refs.addAll(Arrays.asList(s.split(",")));
    } else {
      String ranking =
          hot
              ? "a.views DESC,"
              : latest
                  ? ""
                  : "(a.risk>=60 AND a.decision='AUTO' OR a.decision='FOLD')"
                        + " ASC,((a.views+300)/(24+GREATEST(0,4*TIMESTAMPDIFF(HOUR,a.published,NOW()))))"
                        + " DESC,";
      for (var r :
          db.rows(
              "SELECT a.id,a.revision"
                  + LIVE
                  + " AND (?='' OR a.topic=?) ORDER BY "
                  + ranking
                  + "a.published DESC,a.id DESC LIMIT 11 OFFSET ?",
              topic,
              topic,
              offset)) refs.add(r.get("id") + ":" + r.get("revision"));
      try {
        redis.opsForValue().set(key, String.join(",", refs), Duration.ofSeconds(jitter(55)));
      } catch (Exception ignored) {
      }
    }
    List<Map<String, Object>> rows = new ArrayList<>();
    for (String ref : refs.stream().limit(10).toList()) {
      var fragment = "hub:card:" + ref;
      String raw = null;
      try {
        raw = redis.opsForValue().get(fragment);
      } catch (Exception ignored) {
      }
      if (raw != null) {
        rows.add(obj(raw));
        continue;
      }
      var parts = ref.split(":");
      var r = db.one("SELECT " + CARD + LIVE + " AND a.id=? AND a.revision=?", parts[0], parts[1]);
      if (!r.isEmpty()) {
        rows.add(r);
        try {
          redis.opsForValue().set(fragment, json(r), Duration.ofSeconds(jitter(160)));
        } catch (Exception ignored) {
        }
      }
    }
    return new Page(rows, refs.size() > 10);
  }
}
