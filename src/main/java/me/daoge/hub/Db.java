package me.daoge.hub;

import java.util.*;
import org.apache.ibatis.annotations.*;
import org.springframework.stereotype.Component;

// Only internal statements are accepted. User values are always bound through MyBatis.
@Mapper
interface Statements {
  @SelectProvider(type = Db.class, method = "bind")
  List<Map<String, Object>> query(@Param("sql") String sql, @Param("args") Object[] args);

  @UpdateProvider(type = Db.class, method = "bind")
  int change(@Param("sql") String sql, @Param("args") Object[] args);

  @InsertProvider(type = Db.class, method = "bind")
  @Options(useGeneratedKeys = true, keyProperty = "key.id")
  int create(
      @Param("sql") String sql,
      @Param("args") Object[] args,
      @Param("key") Map<String, Object> key);
}

@Component
public class Db {
  private final Statements mapper;

  Db(Statements mapper) {
    this.mapper = mapper;
  }

  public static String bind(Map<String, Object> p) {
    String sql = (String) p.get("sql");
    String[] parts = sql.split("\\?", -1);
    if (parts.length != ((Object[]) p.get("args")).length + 1)
      throw new IllegalArgumentException("Parameter count");
    StringBuilder out = new StringBuilder(parts[0]);
    for (int i = 1; i < parts.length; i++)
      out.append("#{args[").append(i - 1).append("]}").append(parts[i]);
    return out.toString();
  }

  List<Map<String, Object>> rows(String sql, Object... args) {
    return mapper.query(sql, args);
  }

  Map<String, Object> one(String sql, Object... args) {
    return rows(sql, args).stream().findFirst().orElseGet(LinkedHashMap::new);
  }

  long num(String sql, Object... args) {
    return one(sql, args).values().stream()
        .findFirst()
        .map(x -> Long.parseLong(x.toString()))
        .orElse(0L);
  }

  int exec(String sql, Object... args) {
    return mapper.change(sql, args);
  }

  long insert(String sql, Object... args) {
    var id = new HashMap<String, Object>();
    mapper.create(sql, args, id);
    return ((Number) id.get("id")).longValue();
  }
}
