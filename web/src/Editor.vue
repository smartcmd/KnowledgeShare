<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import { useRoute, onBeforeRouteLeave } from 'vue-router'
import { api, covers, topics, toast, router, type Row } from './hub'
import { render } from './markdown'
import { Bold, Heading2, List, Code, Quote, Eye, PenLine } from 'lucide-vue-next'
const draft = ref<Row>({ title: '', topic: '生活', cover: 'desk', body: '' }),
  saved = ref(''),
  busy = ref(false),
  preview = ref(false),
  editor = ref<HTMLTextAreaElement>(),
  id = useRoute().params.id
const changed = computed(() => saved.value !== JSON.stringify(draft.value))
onMounted(async () => {
  if (id) draft.value = await api('/articles/' + id + '?edit=true')
  saved.value = JSON.stringify(draft.value)
})
onBeforeRouteLeave(() => !changed.value || confirm('尚有未保存的修改，确定离开吗？'))
const tools = [
  [Heading2, '二级标题', '\n## ', ''],
  [Bold, '粗体', '**', '**'],
  [List, '列表', '\n- ', ''],
  [Quote, '引用', '\n> ', ''],
  [Code, '代码块', '\n```\n', '\n```\n'],
] as const
function add(before: string, after: string) {
  const e = editor.value
  if (!e) return
  const start = e.selectionStart,
    end = e.selectionEnd
  e.setRangeText(before + e.value.slice(start, end) + after, start, end, 'end')
  draft.value.body = e.value
  e.focus()
  e.setSelectionRange(start + before.length, end + before.length)
}
async function save(status: string) {
  if (!draft.value.title.trim() || (status === 'LIVE' && draft.value.body.trim().length < 15)) {
    toast('请填写标题，发布时正文至少 15 字')
    return
  }
  busy.value = true
  try {
    const res = await api('/articles', 'POST', { ...draft.value, status })
    draft.value = { ...draft.value, ...res, status }
    saved.value = JSON.stringify(draft.value)
    toast(status === 'LIVE' ? '文章已发布' : '草稿已保存')
    if (status === 'LIVE') router.push('/a/' + res.id)
    else if (!id) router.replace('/edit/' + res.id)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="sheet editor">
    <div class="row space">
      <RouterLink class="link" to="/studio">← 创作中心</RouterLink>
      <div class="row">
        <button v-if="draft.status !== 'LIVE'" class="outline" :disabled="busy" @click="save('DRAFT')">
          保存草稿
        </button>
        <button class="primary" :disabled="busy" @click="save('LIVE')">
          {{ draft.status === 'LIVE' ? '更新文章' : '发布文章' }}
        </button>
      </div>
    </div>
    <input class="title" placeholder="写下文章标题" v-model="draft.title" maxlength="100" />
    <div class="row pick">
      <select v-model="draft.topic" aria-label="选择话题">
        <option v-for="t in topics" :key="t">{{ t }}</option>
      </select>
      <span>封面</span
      ><button
        v-for="c in covers"
        :key="c"
        :class="{ selected: c === draft.cover }"
        :aria-label="c"
        @click="draft.cover = c"
      >
        <img :src="'/art/' + c + '.svg'" alt="" />
      </button>
    </div>
    <div class="row toolbar">
      <button
        v-for="[icon, label, before, after] in tools"
        :key="label"
        :title="label"
        :disabled="preview"
        @click="add(before, after)"
      >
        <component :is="icon" :size="19" />
      </button>
      <button class="link" @click="preview = !preview">
        <Eye :size="16" />{{ preview ? '返回编辑' : '预览' }}
      </button>
    </div>
    <div v-if="preview" class="prose" v-html="render(draft.body)"></div>
    <textarea
      v-else
      ref="editor"
      v-model="draft.body"
      placeholder="从一个具体的问题开始，分享你的实践与思考…&#10;&#10;支持 Markdown 格式"
      maxlength="45000"
    ></textarea>
    <p class="quiet">{{ draft.body.length }} 字 · {{ changed ? '有未保存的修改' : '已同步' }}</p>
  </div>
</template>
