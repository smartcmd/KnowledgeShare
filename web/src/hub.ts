import { ref, watch } from 'vue'
import { createRouter, createWebHashHistory } from 'vue-router'
export type Row = Record<string, any>
const Home = () => import('./Home.vue')
export const router = createRouter({
  history: createWebHashHistory(),
  scrollBehavior: (_, __, p) => p || { top: 0 },
  routes: [
    { path: '/', component: Home },
    { path: '/u/:id', component: Home },
    { path: '/a/:id', component: () => import('./Read.vue') },
    { path: '/edit/:id?', component: () => import('./Editor.vue') },
    { path: '/studio', component: () => import('./Studio.vue') },
    { path: '/admin', component: () => import('./Admin.vue') },
    { path: '/:any(.*)*', redirect: '/' },
  ],
})
export const me = ref<Row>({}),
  login = ref(false),
  msg = ref(''),
  clean = ref(true)
export const modeKey = () => 'hub:clean:' + (me.value.id || 'guest')
watch(
  () => me.value.id,
  () => {
    clean.value = localStorage.getItem(modeKey()) !== 'off'
  },
  { immediate: true },
)
export const topics = ['效率', '技术', '生活', '学习', '设计', '职场', '摄影']
export const covers = ['desk', 'code', 'mountain', 'book', 'shape', 'coffee']
let timer = 0
export function toast(s: string) {
  msg.value = s
  clearTimeout(timer)
  timer = window.setTimeout(() => (msg.value = ''), 3400)
}
export function must() {
  if (!me.value.id) login.value = true
  return !!me.value.id
}
export function go(path: string) {
  if (must()) router.push(path)
}
export const hdr = { 'Content-Type': 'application/json', 'X-Hub': 'web' }
export async function api(path: string, method = 'GET', data?: Row) {
  const r = await fetch('/api' + path, {
    method,
    headers: hdr,
    body: data ? JSON.stringify(data) : undefined,
  })
  const text = await r.text()
  const v = (text && text.startsWith('{')) || text.startsWith('[') ? JSON.parse(text) : {}
  if (!r.ok) {
    if (r.status === 401) {
      me.value = {}
      login.value = true
    }
    const e = v.message || '操作未完成，请稍后重试'
    toast(e)
    throw new Error(e)
  }
  return v
}
export async function reactTo(a: Row, kind: 'like' | 'save') {
  if (!must() || a.busy) return
  a.busy = true
  const prop = kind === 'like' ? 'liked' : 'saved',
    active = !a[prop]
  try {
    await api('/articles/' + a.id + '/' + kind, 'PUT', { active })
    a[prop] = active
    a[kind + 's'] = Math.max(0, +a[kind + 's'] + (active ? 1 : -1))
    if (kind === 'save') toast(active ? '已加入收藏夹' : '已取消收藏')
  } finally {
    a.busy = false
  }
}
export async function follow(p: Row) {
  if (!must()) return
  const active = !p.followed
  await api('/users/' + (p.uid || p.id) + '/follow', 'PUT', { active })
  p.followed = active
  if ('followers' in p) p.followers = Math.max(0, p.followers + (active ? 1 : -1))
  toast(active ? '已关注，可在关注页查看更新' : '已取消关注')
}
export function when(ts: number) {
  const m = Math.max(0, Math.floor((Date.now() / 1000 - ts) / 60))
  return m < 1
    ? '刚刚'
    : m < 60
      ? m + ' 分钟前'
      : m < 1440
        ? Math.floor(m / 60) + ' 小时前'
        : m < 10080
          ? Math.floor(m / 1440) + ' 天前'
          : new Date(ts * 1000).toLocaleDateString('zh-CN')
}
export const folded = (a: Row) => a.decision === 'FOLD' || (a.decision === 'AUTO' && a.risk >= 60)
export const feedback = ref<Row | null>(null)
export function flag(a: Row) {
  if (must()) feedback.value = a
}
export const compact = (v: number) =>
  v >= 10000 ? (v / 10000).toFixed(1) + '万' : v >= 1000 ? (v / 1000).toFixed(1) + 'k' : String(v || 0)
