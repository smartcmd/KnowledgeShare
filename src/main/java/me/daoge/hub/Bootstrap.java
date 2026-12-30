package me.daoge.hub;

import static me.daoge.hub.Hub.*;

import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class Bootstrap implements ApplicationRunner {
  private final Db db;

  Bootstrap(Db db) {
    this.db = db;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) throws Exception {
    if (db.num("SELECT COUNT(*) FROM users WHERE role='ADMIN'") == 0) {
      String pass = env("ADMIN_PASSWORD", "");
      if (pass.length() < 14)
        throw new IllegalStateException("Set ADMIN_PASSWORD with 14+ characters");
      db.exec(
          "INSERT INTO users(username,name,pass,role) VALUES('admin','干货铺编辑部',?,'ADMIN')",
          Auth.PASSWORD.encode(pass));
    }
    if (!"true".equals(env("SEED", "false")) || db.num("SELECT count(*) FROM articles") > 0) return;
    var data = JSON.readTree(new ClassPathResource("starter.json").getInputStream());
    Map<String, Long> people = new LinkedHashMap<>();
    for (var s : data) {
      var m = obj(s.toString());
      String name = str(m, "name");
      long uid =
          people.computeIfAbsent(
              name,
              k ->
                  db.insert(
                      "INSERT INTO users(username,pass,name,bio) VALUES(?,?,?,?)",
                      "editor_" + people.size(),
                      Auth.PASSWORD.encode(UUID.randomUUID().toString()),
                      name,
                      m.get("bio")));
      String body = str(m, "body"), title = str(m, "title");
      long id =
          db.insert(
              "INSERT INTO"
                  + " articles(uid,title,body,summary,topic,cover,status,views,published,updated,fingerprint)"
                  + " VALUES(?,?,?,?,?,?,'LIVE',?,TIMESTAMPADD(HOUR,-?,NOW(3)),TIMESTAMPADD(HOUR,-?,NOW(3)),?)",
              uid,
              title,
              body,
              Governance.excerpt(body),
              m.get("topic"),
              m.get("cover"),
              n(m, "views"),
              n(m, "hours"),
              n(m, "hours"),
              hash(title + "\n" + body));
      db.exec("INSERT INTO jobs(aid,rev) VALUES(?,1)", id);
    }
    for (var r : db.rows("SELECT id,uid FROM articles")) {
      long id = n(r, "id");
      for (long u : people.values()) {
        if (u == n(r, "uid")) continue;
        if ((u + id) % 4 != 1)
          db.exec("INSERT INTO actions(aid,uid,kind,active,ver) VALUES(?,?,'like',1,1)", id, u);
        if ((u * id) % 3 == 0 || u == 2)
          db.exec("INSERT INTO actions(aid,uid,kind,active,ver) VALUES(?,?,'save',1,1)", id, u);
      }
    }
    db.exec("UPDATE meta SET v=v+1 WHERE k='feed'");
  }
}
