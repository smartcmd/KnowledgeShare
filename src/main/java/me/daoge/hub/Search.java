package me.daoge.hub;

import static me.daoge.hub.Hub.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;
import org.springframework.ai.openai.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
class Search {
  static final Pattern HEADING = Pattern.compile("(?m)^(#{1,6})[ \\t]+(.+)$");

  record Passage(int section, String title, String text) {}

  static List<Passage> split(String title, String body) {
    List<Passage> result = new ArrayList<>();
    String current = title;
    int pos = 0, section = 0;
    var m = HEADING.matcher(body);
    while (m.find()) {
      slice(result, section, current, body.substring(pos, m.start()));
      current = m.group(2).strip();
      pos = m.end();
      section++;
    }
    slice(result, section, current, body.substring(pos));
    return result;
  }

  static void slice(List<Passage> out, int section, String title, String part) {
    part = part.strip();
    for (int i = 0; i < part.length(); i += 480) {
      int end = Math.min(i + 560, part.length());
      out.add(new Passage(section, title, part.substring(i, end)));
      if (end == part.length()) break;
    }
  }

  final Db db;
  final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
  final String es = env("ES_URL", "http://es:9200");
  final OpenAiEmbeddingModel embed;
  final OpenAiChatModel chat;
  final AtomicBoolean ready = new AtomicBoolean();
  final String version =
      hash("slices-v1:" + env("EMBED_URL", "") + ":" + env("EMBED_MODEL", "")).substring(0, 12);
  final String vectors = "hub-chunks-" + version;

  Search(Db db) {
    this.db = db;
    embed =
        env("EMBED_KEY", "").isBlank()
            ? null
            : OpenAiEmbeddingModel.builder()
                .options(
                    OpenAiEmbeddingOptions.builder()
                        .apiKey(env("EMBED_KEY", ""))
                        .baseUrl(env("EMBED_URL", ""))
                        .model(env("EMBED_MODEL", ""))
                        .maxRetries(1)
                        .timeout(Duration.ofSeconds(25))
                        .build())
                .build();
    chat =
        env("CHAT_KEY", "").isBlank()
            ? null
            : OpenAiChatModel.builder()
                .options(
                    OpenAiChatOptions.builder()
                        .apiKey(env("CHAT_KEY", ""))
                        .baseUrl(env("CHAT_URL", ""))
                        .model(env("CHAT_MODEL", ""))
                        .maxRetries(0)
                        .timeout(Duration.ofSeconds(60))
                        .build())
                .build();
  }

  JsonNode rest(String method, String path, Object data) {
    try {
      var req =
          HttpRequest.newBuilder(URI.create(es + "/" + path))
              .timeout(Duration.ofSeconds(10))
              .header("Content-Type", "application/json")
              .method(
                  method,
                  data == null
                      ? HttpRequest.BodyPublishers.noBody()
                      : HttpRequest.BodyPublishers.ofString(json(data)))
              .build();
      var res = http.send(req, HttpResponse.BodyHandlers.ofString());
      if (res.statusCode() == 404 && (method.equals("HEAD") || method.equals("DELETE")))
        return null;
      if (res.statusCode() >= 300)
        throw new IllegalStateException("ES " + path + " status " + res.statusCode());
      return method.equals("HEAD") ? JSON.createObjectNode() : JSON.readTree(res.body());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  synchronized void ensure() {
    if (ready.get()) return;
    var settings = map("number_of_shards", 1, "number_of_replicas", 0);
    if (rest("HEAD", "hub-text", null) == null) {
      var type = map("type", "text", "analyzer", "cjk");
      rest(
          "PUT",
          "hub-text",
          map(
              "settings",
              settings,
              "mappings",
              map("properties", map("title", type, "body", type, "topic", type))));
      db.exec(
          "INSERT IGNORE INTO jobs(aid,rev) SELECT id,revision FROM articles WHERE status='LIVE'");
    }
    if (embed != null) {
      if (rest("HEAD", vectors, null) == null) {
        rest(
            "PUT",
            vectors,
            map(
                "settings",
                settings,
                "mappings",
                map(
                    "properties",
                    map(
                        "vector",
                        map("type", "dense_vector", "index", true, "similarity", "cosine"),
                        "aid",
                        map("type", "long"),
                        "fp",
                        map("type", "keyword")))));
        db.exec("UPDATE articles SET indexed=''");
      }
      db.exec(
          "INSERT IGNORE INTO jobs(aid,rev) SELECT id,revision FROM articles WHERE status='LIVE'"
              + " AND indexed<>CONCAT(fingerprint,?)",
          version);
    }
    ready.set(true);
  }

  List<Long> find(String q) {
    List<Long> ids = new ArrayList<>();
    try {
      var hits =
          rest(
              "POST",
              "hub-text/_search",
              map(
                  "size",
                  150,
                  "_source",
                  false,
                  "query",
                  map(
                      "multi_match",
                      map(
                          "query",
                          q,
                          "fields",
                          List.of("title^4", "topic^2", "body"),
                          "operator",
                          "and"))));
      for (var h : hits.path("hits").path("hits")) ids.add(h.get("_id").asLong());
    } catch (Exception ignored) {
      ready.set(false);
    }
    return ids;
  }

  @Scheduled(fixedDelay = 1800, initialDelay = 4500)
  void sync() {
    try {
      ensure();
    } catch (Exception e) {
      return;
    }
    for (var job :
        db.rows(
            "SELECT a.*,j.step,j.tries FROM jobs j JOIN articles a ON j.aid=a.id AND"
                + " j.rev=a.revision WHERE j.due<=NOW() ORDER BY j.step='text' DESC,j.due LIMIT"
                + " 8")) {
      long id = n(job, "id"), rev = n(job, "revision");
      try {
        index(job);
        db.exec("DELETE FROM jobs WHERE aid=? AND rev=?", id, rev);
      } catch (Exception ex) {
        LoggerFactory.getLogger(Search.class)
            .warn("Index retry article={} reason={}", id, ex.getClass().getSimpleName());
        db.exec(
            "UPDATE jobs SET"
                + " tries=tries+1,due=TIMESTAMPADD(SECOND,LEAST(1800,10*POW(2,LEAST(tries,8))),NOW())"
                + " WHERE aid=? AND rev=?",
            id,
            rev);
      }
    }
  }

  void index(Map<String, Object> a) {
    long id = n(a, "id"), rev = n(a, "revision");
    String fp = str(a, "fingerprint");
    var selector = map("term", map("aid", id));
    if (!"LIVE".equals(a.get("status"))) {
      rest("DELETE", "hub-text/_doc/" + id, null);
      if (embed != null)
        rest("POST", vectors + "/_delete_by_query?refresh=true", map("query", selector));
      db.exec("UPDATE articles SET indexed='' WHERE id=? AND revision=?", id, rev);
      return;
    }
    if ("text".equals(a.get("step"))) {
      rest(
          "PUT",
          "hub-text/_doc/" + id,
          map("title", a.get("title"), "topic", a.get("topic"), "body", a.get("body")));
      db.exec("UPDATE jobs SET step='vector' WHERE aid=? AND rev=?", id, rev);
    }
    if (embed == null || (fp + version).equals(a.get("indexed"))) return;
    var pieces = split(str(a, "title"), str(a, "body"));
    check(pieces.size() <= 180, "文章分段过多");
    int pos = 0;
    for (int start = 0; start < pieces.size(); start += 12) {
      var batch = pieces.subList(start, Math.min(start + 12, pieces.size()));
      var values = embed.embed(batch.stream().map(p -> p.title() + "\n" + p.text()).toList());
      for (int i = 0; i < batch.size(); i++) {
        var p = batch.get(i);
        rest(
            "PUT",
            vectors + "/_doc/" + id + "-" + fp + "-" + pos++,
            map(
                "aid",
                id,
                "fp",
                fp,
                "vector",
                values.get(i),
                "section",
                p.section(),
                "title",
                p.title(),
                "text",
                p.text()));
      }
    }
    rest("POST", vectors + "/_refresh", null);
    if (db.exec("UPDATE articles SET indexed=? WHERE id=? AND revision=?", fp + version, id, rev)
        > 0)
      rest(
          "POST",
          vectors + "/_delete_by_query",
          map(
              "query",
              map("bool", map("filter", selector, "must_not", map("term", map("fp", fp))))));
  }

  List<Passage> nearest(Map<String, Object> a, String question) {
    var filters =
        List.of(map("term", map("aid", n(a, "id"))), map("term", map("fp", a.get("fingerprint"))));
    var knn =
        map(
            "field",
            "vector",
            "query_vector",
            embed.embed(question),
            "k",
            5,
            "num_candidates",
            50,
            "filter",
            filters);
    var res =
        rest(
            "POST",
            vectors + "/_search",
            map("size", 5, "knn", knn, "_source", List.of("section", "title", "text")));
    List<Passage> out = new ArrayList<>();
    for (var h : res.path("hits").path("hits")) {
      var s = h.path("_source");
      out.add(
          new Passage(
              s.path("section").asInt(), s.path("title").asText(), s.path("text").asText()));
    }
    return out;
  }
}
