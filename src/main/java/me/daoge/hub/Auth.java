package me.daoge.hub;

import static me.daoge.hub.Hub.*;

import com.github.benmanes.caffeine.cache.*;
import jakarta.servlet.http.*;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.*;

@RestController
@RequestMapping("/api")
class Auth implements WebMvcConfigurer, HandlerInterceptor {
  static final BCryptPasswordEncoder PASSWORD = new BCryptPasswordEncoder(11);
  private final Db db;
  private final Cache<String, AtomicInteger> limits =
      Caffeine.newBuilder().maximumSize(20000).expireAfterWrite(Duration.ofMinutes(1)).build();
  private final SecureRandom random = new SecureRandom();

  Auth(Db db) {
    this.db = db;
  }

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry.addInterceptor(this).addPathPatterns("/api/**");
  }

  @Override
  public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
    res.setHeader("Cache-Control", "no-store");
    if (!"GET".equals(req.getMethod())) {
      if (!"web".equals(req.getHeader("X-Hub"))
          || "cross-site".equals(req.getHeader("Sec-Fetch-Site")))
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "请从本站操作");
      String path = req.getRequestURI();
      int cap =
          path.endsWith("register")
              ? 5
              : path.endsWith("login") ? 18 : path.endsWith("/ask") ? 10 : 120;
      String ip = Optional.ofNullable(req.getHeader("X-Real-IP")).orElse(req.getRemoteAddr());
      if (limits.get(ip + ":" + cap, k -> new AtomicInteger()).incrementAndGet() > cap)
        throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "操作频繁，请稍后重试");
    }
    return true;
  }

  Map<String, Object> user(String token) {
    if (token == null || token.isBlank()) return new HashMap<>();
    return db.one(
        "SELECT u.id,u.username,u.name,u.role,u.bio FROM sessions s JOIN users u ON u.id=s.uid"
            + " WHERE token=? AND expires>NOW() AND u.active=1",
        hash(token));
  }

  long require(String token) {
    long uid = n(user(token), "id");
    if (uid == 0) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
    return uid;
  }

  long admin(String token) {
    var u = user(token);
    if (!"ADMIN".equals(u.get("role")))
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要管理员权限");
    return n(u, "id");
  }

  @GetMapping("/me")
  Map<String, Object> me(@CookieValue(defaultValue = "") String sid) {
    return user(sid);
  }

  @org.springframework.transaction.annotation.Transactional
  @PostMapping("/profile")
  public Map<String, Object> profile(
      @CookieValue(defaultValue = "") String sid, @RequestBody Map<String, String> form) {
    long id = require(sid);
    db.exec(
        "UPDATE users SET name=?,bio=? WHERE id=?",
        text(form, "name", 1, 30),
        text(form, "bio", 0, 200),
        id);
    db.exec("UPDATE articles SET revision=revision+1 WHERE uid=? AND status='LIVE'", id);
    db.exec("UPDATE jobs j JOIN articles a ON j.aid=a.id SET j.rev=a.revision WHERE a.uid=?", id);
    db.exec("UPDATE meta SET v=v+1 WHERE k='feed'");
    return user(sid);
  }

  @PostMapping({"/login", "/register"})
  Map<String, Object> login(
      @RequestBody Map<String, String> form, HttpServletRequest req, HttpServletResponse res) {
    String username = str(form, "username").strip().toLowerCase(Locale.ROOT),
        pass = str(form, "password");
    check(username.matches("[a-z0-9_]{3,28}"), "账号用 3–28 位字母、数字或下划线");
    check(
        pass.length() >= 8 && pass.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72,
        "密码至少 8 位且不超过 72 字节");
    if (req.getRequestURI().endsWith("register")) {
      try {
        db.exec(
            "INSERT INTO users(username,name,pass) VALUES(?,?,?)",
            username,
            text(form, "name", 1, 30),
            PASSWORD.encode(pass));
      } catch (DuplicateKeyException e) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "这个账号已被使用");
      }
    }
    var row = db.one("SELECT id,pass FROM users WHERE username=? AND active=1", username);
    check(!row.isEmpty() && PASSWORD.matches(pass, str(row, "pass")), "账号或密码有误，或账号已停用");
    byte[] key = new byte[32];
    random.nextBytes(key);
    String token = HexFormat.of().formatHex(key);
    db.exec(
        "INSERT INTO sessions VALUES(?,?,DATE_ADD(NOW(),INTERVAL 14 DAY))",
        hash(token),
        n(row, "id"));
    cookie(res, token);
    return user(token);
  }

  void cookie(HttpServletResponse res, String token) {
    res.addHeader(
        "Set-Cookie",
        ResponseCookie.from("sid", token)
            .httpOnly(true)
            .secure(Boolean.parseBoolean(env("COOKIE_SECURE", "true")))
            .path("/")
            .sameSite("Lax")
            .maxAge(Duration.ofDays(token.isEmpty() ? 0 : 14))
            .build()
            .toString());
  }

  @PostMapping("/logout")
  void logout(@CookieValue(defaultValue = "") String sid, HttpServletResponse res) {
    db.exec("DELETE FROM sessions WHERE token=?", hash(sid));
    cookie(res, "");
  }

  @Scheduled(fixedDelay = 3600000)
  void purge() {
    db.exec("DELETE FROM sessions WHERE expires<NOW()");
    db.exec("DELETE FROM outbox WHERE done<NOW()-INTERVAL 7 DAY LIMIT 10000");
  }

  @GetMapping("/health")
  Map<String, Object> health() {
    return Map.of(
        "status",
        db.num("SELECT 1") == 1 ? "UP" : "DOWN",
        "chat",
        !env("CHAT_KEY", "").isBlank(),
        "embedding",
        !env("EMBED_KEY", "").isBlank());
  }
}

@RestControllerAdvice
class Errors {
  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<?> status(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode())
        .body(Map.of("message", String.valueOf(e.getReason())));
  }

  @ExceptionHandler(IllegalArgumentException.class)
  ResponseEntity<?> bad() {
    return ResponseEntity.badRequest().body(Map.of("message", "请求格式有误"));
  }
}
