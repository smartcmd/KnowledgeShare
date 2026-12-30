<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, computed } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, ThumbsUp, Bookmark, Share2, Flag, Send, Sparkles } from 'lucide-vue-next'
import { api, me, router, must, flag, folded, follow, reactTo, toast, when, hdr, type Row } from './hub'
import Avatar from './Avatar.vue'
import { render } from './markdown'
const id = Number(useRoute().params.id)
const a = ref<Row>({}),
  body = ref<HTMLElement>(),
  q = ref(''),
  question = ref(''),
  evidence = ref<Row[]>([]),
  notice = ref(''),
  busy = ref(false),
  error = ref(''),
  status = ref('')
const toc = ref<string[]>([])
const html = computed(() => render(a.value.body || ''))
let controller: AbortController | undefined
onMounted(async () => {
  try {
    a.value = await api('/articles/' + id)
    await nextTick()
    toc.value = headings().map((h) => h.textContent || '')
  } catch (e: any) {
    error.value = e.message
  }
})
onUnmounted(() => controller?.abort())
function headings() {
  return [...(body.value?.querySelectorAll('h1,h2,h3,h4,h5,h6') || [])] as HTMLElement[]
}
function jump(i: number, quote = '') {
  const container = body.value
  if (!container) return
  const elements = headings()
  let el = elements[i - 1] || container
  container.querySelectorAll('.lit').forEach((e) => e.classList.remove('lit'))
  if (quote) {
    const nodes = [...container.querySelectorAll('p,li,pre,blockquote,td')] as HTMLElement[]
    const match =
      nodes.find((n) => n.textContent?.includes(quote)) ||
      nodes.find((n) => n.textContent?.includes(quote.replace(/[*_`#]/g, '').slice(0, 18)))
    if (match) el = match
    el.classList.add('lit')
  }
  el.scrollIntoView({ behavior: 'smooth', block: 'center' })
}
async function share() {
  try {
    await navigator.clipboard.writeText(location.href)
    toast('文章链接已复制')
  } catch {
    toast('请复制浏览器地址栏中的链接')
  }
}
async function ask() {
  if (!q.value.trim() || !must() || busy.value) return
  question.value = q.value.trim()
  q.value = ''
  busy.value = true
  notice.value = ''
  status.value = '正在查找依据…'
  evidence.value = []
  controller = new AbortController()
  try {
    const r = await fetch('/api/articles/' + id + '/ask', {
      method: 'POST',
      headers: hdr,
      body: JSON.stringify({ question: question.value }),
      signal: controller.signal,
    })
    if (!r.ok || !r.body) {
      notice.value = r.status === 429 ? '提问次数已达上限，请稍后再试。' : '请求未完成，请稍后重试。'
      return
    }
    const reader = r.body.getReader(),
      decoder = new TextDecoder()
    let buf = ''
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      buf += decoder.decode(value, { stream: true }).replaceAll('\r', '')
      let end
      while ((end = buf.indexOf('\n\n')) !== -1) {
        const chunk = buf.slice(0, end)
        buf = buf.slice(end + 2)
        const event = chunk.match(/^event:\s*(\w+)/m)?.[1],
          payload = chunk.match(/^data:(.*)$/m)?.[1]
        if (!payload) continue
        const d = JSON.parse(payload)
        if (event === 'progress') status.value = d.message
        if (event === 'notice') {
          notice.value = d.message
          for (const p of d.refs || []) evidence.value.push({ ...p, quote: p.text.slice(0, 120) })
        }
        if (event === 'evidence') evidence.value.push(d)
      }
    }
  } catch {
    notice.value = '本次问答未完成，请稍后重试。'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="layout readlayout" v-if="a.id">
    <section class="sheet reading">
      <RouterLink to="/" class="row back"><ArrowLeft :size="16" />回到首页</RouterLink>
      <h1>{{ a.title }}</h1>
      <div class="by row">
        <RouterLink class="row" :to="'/u/' + a.uid"><Avatar :id="a.uid" />{{ a.author }}</RouterLink>
        <button v-if="me.id !== a.uid" class="link" @click="follow(a)">
          {{ a.followed ? '已关注' : '+ 关注' }}
        </button>
        <span>{{ a.published ? when(a.published) : '草稿' }}</span><em>{{ a.topic }}</em>
        <RouterLink class="link" v-if="me.id === a.uid" :to="'/edit/' + id">编辑</RouterLink>
      </div>
      <p v-if="folded(a) || (a.risk >= 15 && a.decision === 'AUTO')" class="warn">
        {{ folded(a) ? '疑似推广' : '商业关联提示' }} · {{ a.reason || '编辑复核' }}
        <button @click="flag(a)">反馈</button>
      </p>
      <article class="prose" ref="body" v-html="html" />
      <div class="row actions" v-if="a.status === 'LIVE'">
        <button :class="{ green: a.liked }" @click="reactTo(a, 'like')">
          <ThumbsUp />{{ a.liked ? '已赞' : '点赞' }} {{ a.likes }}
        </button>
        <button :class="{ green: a.saved }" @click="reactTo(a, 'save')">
          <Bookmark />{{ a.saved ? '已收藏' : '收藏' }} {{ a.saves }}
        </button>
        <button @click="share"><Share2 />分享</button
        ><button @click="flag(a)"><Flag />{{ folded(a) ? '反馈误判' : '举报' }}</button>
      </div>
      <a
        href="#question"
        class="phoneAsk primary"
        @click.prevent="($refs.qa as HTMLElement).scrollIntoView({ behavior: 'smooth' })"
        ><Sparkles :size="16" />向本文提问</a
      >
    </section>
    <aside class="side askSide">
      <div ref="qa" class="sheet qa" v-if="a.status === 'LIVE'">
        <h3 class="row green"><Sparkles :size="20" />问问这篇文章</h3>
        <p class="quiet">仅根据本文作答，点击引用可核对原文。</p>
        <div v-if="question" class="answers" aria-live="polite">
          <b>{{ question }}</b>
          <p v-if="busy" class="green">{{ status }}</p>
          <div v-for="(e, i) in evidence" :key="i">
            <p>{{ e.answer }}</p>
            <button class="cite" @click="jump(e.section, e.quote)">
              <strong>[{{ i + 1 }}] {{ e.title }} ↗</strong>{{ e.quote }}
            </button>
          </div>
          <p v-if="notice">{{ notice }}</p>
        </div>
        <button
          v-else
          class="example"
          @click="
            () => {
              q = '这篇文章有哪些可以直接实践的建议？'
              ask()
            }
          "
        >
          有哪些可以直接实践的建议？ ↗
        </button>
        <form @submit.prevent="ask">
          <textarea
            v-model="q"
            :disabled="busy"
            placeholder="输入关于文章的问题…"
            maxlength="350"
            @keydown.enter.exact.prevent="ask"
          ></textarea
          ><button class="primary" :disabled="!q.trim() || busy" aria-label="发送">
            <Send :size="16" />
          </button>
        </form>
      </div>
      <div v-if="toc.length" class="sheet toc">
        <h3>文章目录</h3>
        <button v-for="(t, i) in toc" :key="i" @click="jump(i + 1)">{{ t }}</button>
      </div>
    </aside>
  </div>
  <div v-else class="empty">{{ error || '正在打开文章…' }}</div>
</template>
