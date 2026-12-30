<script setup lang="ts">
import { computed, ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import {
  ThumbsUp,
  Bookmark,
  Eye,
  Leaf,
  ChevronDown,
  ArrowUpRight,
  ShieldAlert,
  Compass,
  Ellipsis,
  Settings2,
  TrendingUp,
} from 'lucide-vue-next'
import {
  me,
  api,
  clean,
  modeKey,
  compact,
  flag,
  folded,
  follow,
  topics,
  reactTo,
  toast,
  when,
  router,
  type Row,
} from './hub'
import Avatar from './Avatar.vue'
const route = useRoute()
const topic = ref(''),
  tab = ref('recommend'),
  view = String(route.query.view || ''),
  query = String(route.query.q || ''),
  uid = Number(route.params.id) || 0
const list = ref<Row[]>([]),
  popular = ref<Row[]>([]),
  profile = ref<Row>({}),
  relations = ref<Row[]>([]),
  relation = ref(''),
  edit = ref(false)
const open = ref(new Set<number>()),
  options = ref(0),
  more = ref(false),
  busy = ref(false),
  page = ref(1),
  failed = ref(false)
const special = !!(uid || query || view)
const feature = computed(
  () => popular.value.find((p) => p.cover === 'book' && !folded(p)) || popular.value.find((p) => !folded(p)),
)
let serial = 0
async function load(next = false) {
  const v = ++serial
  busy.value = true
  failed.value = false
  const p = next ? page.value + 1 : 1
  try {
    const res = await api(
      '/feed?' +
        new URLSearchParams({
          page: String(p),
          q: query,
          author: String(uid),
          topic: topic.value,
          tab: view || tab.value,
        }),
    )
    if (v !== serial) return
    list.value = next ? [...list.value, ...res.items] : res.items
    more.value = res.more
    page.value = p
  } catch {
    failed.value = true
  } finally {
    if (v === serial) busy.value = false
  }
}
function toggle() {
  clean.value = !clean.value
  open.value.clear()
  localStorage.setItem(modeKey(), clean.value ? 'on' : 'off')
}
function show(a: Row) {
  return clean.value && folded(a) && !open.value.has(a.id) && !uid && view !== 'saved'
}
async function people(type: string) {
  relations.value = await api('/users/' + uid + '/relations?type=' + type)
  relation.value = type
}
async function update() {
  await api('/profile', 'POST', profile.value)
  me.value.name = profile.value.name
  edit.value = false
  toast('个人资料已保存')
}
onMounted(async () => {
  load()
  api('/feed?tab=hot').then((r) => (popular.value = r.items))
  if (uid) profile.value = await api('/users/' + uid)
})
</script>
<template>
  <div class="layout" @click="options = 0">
    <section class="maincol">
      <div class="profile sheet" v-if="uid && profile.id">
        <div class="row">
          <Avatar :id="uid" />
          <div class="flex">
            <h2>{{ profile.name }}</h2>
            <p>{{ profile.bio || '还没有填写个人介绍' }}</p>
          </div>
          <button v-if="me.id !== uid" class="outline" @click="follow(profile)">
            {{ profile.followed ? '已关注' : '+ 关注' }}</button><button
            v-else
            class="outline"
            @click="edit = !edit"
          >
            <Settings2 :size="15" />编辑资料
          </button>
        </div>
        <div v-if="edit" class="form">
          <input v-model="profile.name" maxlength="30" /><textarea
            v-model="profile.bio"
            maxlength="200"
          ></textarea
          ><button class="primary" @click="update">保存</button>
        </div>
        <div class="row stats">
          <span>{{ profile.articles }} 篇文章</span
          ><button @click="people('following')">{{ profile.following || 0 }} 关注</button
          ><button @click="people('fans')">{{ profile.followers || 0 }} 粉丝</button>
        </div>
        <div v-if="relation" class="rel">
          <div class="row space">
            <strong>{{ relation === 'fans' ? '粉丝' : '关注' }}</strong><button @click="relation = ''">
              收起
            </button>
          </div>
          <p v-if="!relations.length">还没有记录</p>
          <RouterLink v-for="u in relations" :key="u.id" :to="'/u/' + u.id" class="row"
            ><Avatar :id="u.id" />{{ u.name }}</RouterLink
          >
        </div>
      </div>
      <div class="sheet feed">
        <div class="tabs row">
          <template v-if="!special"
            ><button
              v-for="t in [
                ['recommend', '推荐'],
                ['latest', '最新'],
                ['hot', '热门'],
              ]"
              :key="t[0]"
              :class="{ active: tab === t[0] }"
              @click="
                () => {
                  tab = t[0]
                  load()
                }
              "
            >
              {{ t[1] }}
            </button></template
          >
          <h2 v-else>
            {{
              query
                ? '“' + query + '” 的搜索结果'
                : uid
                  ? '发布的文章'
                  : view === 'saved'
                    ? '我的收藏'
                    : '关注动态'
            }}
          </h2>
          <button
            v-if="!uid && view !== 'saved'"
            role="switch"
            :aria-checked="clean"
            class="toggle row"
            :class="{ green: clean }"
            @click="toggle"
            title="自动折叠疑似推广，随时可以展开"
          >
            <Leaf :size="16" />干货模式<i></i>
          </button>
        </div>
        <div v-if="!special" class="chips">
          <button
            v-for="t in ['', ...topics]"
            :key="t"
            :class="{ chosen: topic === t }"
            @click="
              () => {
                topic = t
                load()
              }
            "
          >
            {{ t || '全部' }}
          </button>
        </div>
        <div v-for="a in list" :key="a.id" class="post" :class="{ fold: show(a) }">
          <template v-if="show(a)"
            ><div class="row">
              <ShieldAlert :size="18" />已折叠疑似推广
              <button class="link" @click="open.add(a.id)">展开文章</button
              ><button @click="flag(a)">反馈误判</button>
            </div>
            <p>{{ a.reason || '管理员复核后折叠' }}</p></template
          >
          <template v-else>
            <div class="postcontent">
              <div class="by row">
                <RouterLink :to="'/u/' + a.uid" class="row"><Avatar :id="a.uid" />{{ a.author }}</RouterLink
                ><b>·</b>{{ when(a.published) }}<em>{{ a.topic }}</em>
              </div>
              <RouterLink :to="'/a/' + a.id" class="copy"
                ><h2>{{ a.title }}</h2>
                <p>{{ a.summary }}</p></RouterLink
              >
              <div class="row actions">
                <button
                  :class="{ green: a.liked }"
                  @click="reactTo(a, 'like')"
                  :aria-label="a.liked ? '取消点赞' : '点赞'"
                >
                  <ThumbsUp :size="16" :fill="a.liked ? 'currentColor' : 'none'" />{{ a.likes || '点赞' }}
                </button>
                <button
                  :class="{ green: a.saved }"
                  @click="
                    reactTo(a, 'save').then(() => {
                      if (view === 'saved') load()
                    })
                  "
                  :aria-label="a.saved ? '取消收藏' : '收藏'"
                >
                  <Bookmark :size="16" :fill="a.saved ? 'currentColor' : 'none'" />{{ a.saves || '收藏' }}
                </button>
                <span><Eye :size="17" />{{ compact(a.views) }}</span>
                <span v-if="folded(a)" class="commercial">疑似推广</span
                ><span v-else-if="a.risk >= 15 && a.decision === 'AUTO'" class="commercial">可能含推广</span>
                <button
                  class="dots"
                  aria-label="更多操作"
                  @click.stop="options = options === a.id ? 0 : a.id"
                >
                  <Ellipsis :size="19" />
                </button>
                <div v-if="options === a.id" class="popup sheet">
                  <button @click="flag(a)">{{ folded(a) ? '反馈误判' : '举报推广' }}</button><button
                    v-if="a.uid === me.id"
                    @click="router.push('/edit/' + a.id)"
                  >
                    编辑文章
                  </button>
                </div>
              </div>
            </div>
            <RouterLink class="thumb" :to="'/a/' + a.id" tabindex="-1"
              ><img :src="'/art/' + a.cover + '.svg'" :alt="a.topic + '插画'"
            /></RouterLink>
          </template>
        </div>
        <div v-if="!list.length" class="empty">
          <Compass />
          <h3>
            {{
              failed
                ? '加载失败'
                : busy
                  ? '加载中…'
                  : view === 'saved'
                    ? '收藏喜欢的文章，在这里重读'
                    : view === 'following'
                      ? '关注作者，及时查看新文章'
                      : '还没有相关内容'
            }}
          </h3>
          <button v-if="failed" class="link" @click="load()">重试</button
          ><RouterLink v-else-if="!busy" to="/" class="link">浏览首页</RouterLink>
        </div>
        <button v-if="more" class="more" :disabled="busy" @click="load(true)">
          {{ busy ? '加载中…' : '加载更多' }}<ChevronDown :size="16" />
        </button>
      </div>
    </section>
    <aside class="side">
      <RouterLink v-if="feature" :to="'/a/' + feature.id" class="feature sheet">
        <img src="/art/feature.svg" alt="" /><span class="featuredLabel"
          ><Bookmark :size="14" fill="currentColor" />编辑精选</span
        >
        <div>
          <h3>{{ feature.title }}</h3>
          <p class="row">{{ feature.author }} <b>·</b> {{ feature.topic }} <ArrowUpRight :size="17" /></p>
        </div>
      </RouterLink>
      <div class="ranking sheet">
        <h3 class="row"><TrendingUp :size="20" color="#108765" />热读榜</h3>
        <RouterLink
          v-for="(p, i) in popular.filter((x) => !clean || !folded(x)).slice(0, 5)"
          :key="p.id"
          :to="'/a/' + p.id"
        >
          <b>{{ i + 1 }}</b><span>{{ p.title }}</span></RouterLink
        >
      </div>
      <div class="about">
        <span>干货铺 · 知识分享社区</span>
        <p>一起分享值得收藏的经验。</p>
      </div>
    </aside>
  </div>
</template>
