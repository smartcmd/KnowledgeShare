<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  Search,
  PenLine,
  X,
  ChevronDown,
  Bookmark,
  LogOut,
  UserRound,
  ShieldCheck,
  CheckCircle2,
  Menu,
} from 'lucide-vue-next'
import { api, go, login, me, msg, toast, router, feedback, folded } from './hub'
import Avatar from './Avatar.vue'
const route = useRoute(),
  search = ref(''),
  menu = ref(false),
  register = ref(false),
  mobile = ref(false),
  ready = ref(false),
  reason = ref(''),
  pending = ref(false)
const restricted = computed(() => {
  if (route.path === '/admin') return me.value.role !== 'ADMIN'
  return !me.value.id && (['/edit', '/studio'].some((p) => route.path.startsWith(p)) || !!route.query.view)
})
const credentials = ref({ name: '', username: '', password: '' })
onMounted(async () => {
  try {
    me.value = await api('/me')
  } finally {
    ready.value = true
  }
})
watch(
  () => route.fullPath,
  () => {
    menu.value = false
    mobile.value = false
    search.value = String(route.query.q || '')
  },
  { immediate: true },
)
async function auth() {
  pending.value = true
  try {
    me.value = await api(register.value ? '/register' : '/login', 'POST', credentials.value)
    login.value = false
    credentials.value.password = ''
    toast((register.value ? '欢迎加入干货铺，' : '欢迎回来，') + me.value.name)
  } finally {
    pending.value = false
  }
}
async function logout() {
  await api('/logout', 'POST')
  menu.value = false
  me.value = {}
  router.push('/')
}
async function report() {
  const a = feedback.value!
  await api('/articles/' + a.id + '/feedback', 'POST', {
    reason: (folded(a) ? '误判 · ' : '推广 · ') + reason.value,
  })
  feedback.value = null
  reason.value = ''
  toast('感谢反馈，已交给管理员复核')
}
</script>
<template>
  <header class="top">
    <div class="shell bar">
      <RouterLink to="/" class="brand"><img src="/logo.svg" alt="" />干货铺</RouterLink>
      <nav :class="{ mobile }">
        <RouterLink to="/" :class="{ active: route.path === '/' && !route.query.view }">首页</RouterLink>
        <button @click="go('/?view=following')" :class="{ active: route.query.view === 'following' }">
          关注
        </button>
        <button @click="go('/?view=saved')" :class="{ active: route.query.view === 'saved' }">收藏</button>
      </nav>
      <form
        class="search"
        @submit.prevent="router.push({ path: '/', query: search.trim() ? { q: search.trim() } : {} })"
      >
        <Search :size="18" /><input
          v-model="search"
          placeholder="搜索文章、话题或作者"
          maxlength="80"
          aria-label="搜索文章、话题或作者"
        /><button v-if="search" type="button" aria-label="清空" @click="search = ''"><X :size="15" /></button>
      </form>
      <button class="primary write" @click="go('/edit')"><PenLine :size="16" /><span>写文章</span></button>
      <button
        v-if="!me.id"
        class="signin"
        @click="
          () => {
            login = true
            register = false
          }
        "
      >
        登录
      </button>
      <div v-else class="userMenu">
        <button class="row" @click="menu = !menu" aria-label="个人菜单">
          <Avatar :id="me.id" /><ChevronDown :size="14" />
        </button>
        <div v-if="menu" class="menu sheet" @click="menu = false">
          <strong>{{ me.name }}</strong> <RouterLink :to="'/u/' + me.id"><UserRound />个人主页</RouterLink
          ><RouterLink to="/studio"><PenLine />创作中心</RouterLink>
          <RouterLink to="/?view=saved"><Bookmark />收藏夹</RouterLink
          ><RouterLink v-if="me.role === 'ADMIN'" to="/admin"><ShieldCheck />管理后台</RouterLink>
          <button @click="logout"><LogOut />退出登录</button>
        </div>
      </div>
      <button class="hamb" aria-label="导航" @click="mobile = !mobile"><Menu /></button>
    </div>
  </header>
  <main
    class="shell"
    @click="
      () => {
        menu = false
        mobile = false
      }
    "
  >
    <div v-if="ready && restricted" class="sheet empty">
      <h3>{{ me.id ? '需要管理员权限' : '登录后即可继续' }}</h3>
      <RouterLink v-if="me.id" class="link" to="/">返回首页</RouterLink>
      <button v-else class="primary" @click="login = true">登录干货铺</button>
    </div>
    <RouterView v-else-if="ready" :key="route.fullPath + '-' + me.id" />
  </main>
  <div v-if="login" class="shade" @click.self="login = false">
    <form class="dialog sheet" @submit.prevent="auth">
      <button type="button" aria-label="关闭" class="close" @click="login = false"><X /></button>
      <img width="44" src="/logo.svg" alt="" />
      <h2>{{ register ? '加入干货铺' : '登录干货铺' }}</h2>
      <label v-if="register"
        >昵称<input v-model="credentials.name" placeholder="大家怎么称呼你" maxlength="30" required
      /></label>
      <label
        >账号<input
          v-model="credentials.username"
          autocomplete="username"
          placeholder="3–28 位字母、数字或下划线"
          required
      /></label>
      <label
        >密码<input
          v-model="credentials.password"
          type="password"
          minlength="8"
          :autocomplete="register ? 'new-password' : 'current-password'"
          placeholder="至少 8 位密码"
          required
      /></label>
      <button class="primary" :disabled="pending">
        {{ pending ? '请稍候…' : register ? '创建账号' : '登录' }}
      </button>
      <button type="button" class="link" @click="register = !register">
        {{ register ? '已有账号？去登录' : '还没有账号？立即注册' }}
      </button>
    </form>
  </div>
  <div v-if="feedback" class="shade" @click.self="feedback = null">
    <form class="dialog sheet" @submit.prevent="report">
      <h2>{{ folded(feedback) ? '反馈误判' : '举报推广' }}</h2>
      <p>{{ feedback.title }}</p>
      <textarea
        v-model="reason"
        required
        maxlength="190"
        placeholder="请简要说明原因，方便编辑复核"
      ></textarea>
      <div class="row end">
        <button type="button" @click="feedback = null">取消</button><button class="primary">提交反馈</button>
      </div>
    </form>
  </div>
  <div v-if="msg" class="toast"><CheckCircle2 :size="17" />{{ msg }}</div>
</template>
