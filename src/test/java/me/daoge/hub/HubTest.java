package me.daoge.hub;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class HubTest {
  @Test
  void slicesOverlapOnlyWithinAHeading() {
    var parts = Search.split("主题", "第一段\n## 第一节\n" + "甲".repeat(640) + "\n## 第二节\n乙");
    assertEquals(4, parts.size());
    assertEquals(560, parts.get(1).text().length());
    assertEquals(160, parts.get(2).text().length());
    assertEquals("乙", parts.get(3).text());
    assertEquals(2, parts.get(3).section());
  }

  @Test
  void verifyQuoteAgainstRetrievedPassage() {
    var refs = List.of(new Search.Passage(2, "测试", "连续试坐 30 天，每天 2 小时。"));
    var valid = Questions.verify("{\"i\":1,\"quote\":\"试坐 30 天\",\"answer\":\"试坐三十天\"}", refs);
    assertNotNull(valid);
    assertEquals(2, valid.get("section"));
    assertNull(Questions.verify("{\"i\":1,\"quote\":\"用了一年\",\"answer\":\"耐用\"}", refs));
    assertNull(Questions.verify("{\"i\":2,\"quote\":\"试坐 30 天\",\"answer\":\"试坐三十天\"}", refs));
    assertNull(Questions.verify("NONE", refs));
  }

  @Test
  void ordinaryLinksAndOneReportAreNotEnough() {
    assertEquals(0, Governance.assess("参考文献 https://example.org/source", List.of(), 0, 1).risk());
    assertTrue(Governance.assess("https://example.org/buy?ref=abc", List.of(), 0, 0).risk() < 60);
  }

  @Test
  void repeatedSolicitationIsExplainable() {
    var r =
        Governance.assess(
            "新测评。专属优惠码下单立减，点击购买", List.of(Hub.map("body", "旧测评。专属优惠码下单立减，点击购买")), 3, 0);
    assertTrue(r.risk() >= 60);
    assertTrue(r.reason().contains("重复引流"));
  }

  @Test
  void sqlBindsUserValues() {
    var m =
        Hub.map(
            "sql",
            "SELECT id FROM articles WHERE title=? AND id=?",
            "args",
            new Object[] {"' OR TRUE", 3});
    assertEquals("SELECT id FROM articles WHERE title=#{args[0]} AND id=#{args[1]}", Db.bind(m));
  }

  @Test
  void fingerprintChangesWithArticle() {
    assertEquals(Hub.hash("标题\n正文"), Hub.hash("标题\n正文"));
    assertNotEquals(Hub.hash("标题\n正文"), Hub.hash("标题\n新版"));
  }

  @Test
  void pageExpiryIsBounded() {
    for (int i = 0; i < 200; i++) {
      long ttl = Feed.jitter(60);
      assertTrue(ttl > 60 && ttl <= 80);
    }
  }
}
