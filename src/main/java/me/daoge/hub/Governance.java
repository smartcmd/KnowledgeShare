package me.daoge.hub;

import static me.daoge.hub.Hub.*;

import java.util.*;
import java.util.regex.*;

final class Governance {
  record Result(int risk, String reason) {}

  static final Pattern PROMO =
      Pattern.compile(
          "领券|返佣|返利|优惠码|专属折扣|加[微薇]|扫码进群|私信我|下单立减|限时秒杀|加群领取|买它|带货|佣金链接|代理加盟|推广码|邀请码|点击购买");
  static final Pattern REF =
      Pattern.compile(
          "(?i)https?://[^\\s)）]+(?:[?&](?:aff|ref|invite|coupon|partner|rebate|promo|spm)=|/invite/)[^\\s)）]*");

  static Set<String> phrases(String text) {
    Set<String> out = new HashSet<>();
    for (String s : text.split("[。！!\\n]"))
      if (PROMO.matcher(s).find() || REF.matcher(s).find()) out.add(s.replaceAll("\\s", ""));
    return out;
  }

  static Result assess(String body, List<Map<String, Object>> previous, int recent, int flags) {
    var notes = new ArrayList<String>();
    int score = 0;
    long hits = PROMO.matcher(body).results().count();
    if (hits > 0) {
      score += hits > 2 ? 30 : 15;
      notes.add("含推广用语");
    }
    if (REF.matcher(body).find()) {
      score += 20;
      notes.add("含推广参数");
    }
    var signals = phrases(body);
    int same = 0;
    boolean repeats = false;
    for (var row : previous) {
      var other = str(row, "body");
      if (hash(body.strip()).equals(hash(other.strip()))) same++;
      if (!signals.isEmpty() && !Collections.disjoint(signals, phrases(other))) repeats = true;
    }
    if (repeats) {
      score += 50;
      notes.add("多篇重复引流");
    }
    if (same > 0) {
      score += 60;
      notes.add("重复发布相同内容");
    }
    if (recent >= 4) {
      score += 20;
      notes.add("短时间密集发布");
    }
    if (flags >= 3) {
      score += Math.min(40, flags * 7);
      notes.add("多名读者举报");
    }
    return new Result(Math.min(100, score), String.join(" · ", notes));
  }

  static String excerpt(String body) {
    String clean =
        body.replaceAll("(?s)```.*?```", " ")
            .replaceAll("!?\\[([^]]*)]\\([^)]*\\)", "$1")
            .replaceAll("[#>*_`~]", "")
            .replaceAll("\\s+", " ")
            .strip();
    return clean.substring(0, Math.min(clean.length(), 165));
  }
}
