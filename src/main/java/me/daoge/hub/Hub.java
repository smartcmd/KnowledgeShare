package me.daoge.hub;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication
@EnableScheduling
public class Hub {
  public static void main(String[] args) {
    SpringApplication.run(Hub.class, args);
  }

  @Bean
  ThreadPoolTaskScheduler scheduler() {
    var s = new ThreadPoolTaskScheduler();
    s.setPoolSize(4);
    return s;
  }

  static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

  static String json(Object x) {
    try {
      return JSON.writeValueAsString(x);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static Map<String, Object> obj(String x) {
    try {
      return JSON.readValue(x, new TypeReference<>() {});
    } catch (Exception e) {
      throw new IllegalArgumentException("JSON 格式错误");
    }
  }

  static String hash(String x) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(x.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String str(Map<String, ?> m, String k) {
    return m == null || m.get(k) == null ? "" : m.get(k).toString();
  }

  static long n(Map<String, ?> m, String k) {
    String s = str(m, k);
    return s.isBlank() ? 0 : Long.parseLong(s);
  }

  static void check(boolean ok, String msg) {
    if (!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
  }

  static String text(Map<String, ?> m, String k, int min, int max) {
    var s = str(m, k).strip();
    check(s.length() >= min && s.length() <= max, "请检查输入长度（" + min + "–" + max + " 字符）");
    return s;
  }

  static String env(String key, String fallback) {
    return System.getenv().getOrDefault(key, fallback);
  }

  static Map<String, Object> map(Object... kv) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }
}
