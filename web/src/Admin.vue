<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { api, toast, when, folded, type Row } from './hub'
const data = ref<Row>({ stats: {} }),
  tab = ref('articles'),
  only = ref(false),
  filter = ref('')
async function load() {
  data.value = await api('/admin')
}
onMounted(load)
const labels: Row = { ALLOW: '正常展示', BLOCK: '下架', FOLD: '折叠', DISABLE: '停用', ENABLE: '启用' }
async function review(id: number, action: string) {
  const note = prompt(labels[action] + ' · 请输入处理原因')
  if (!note) return
  await api('/admin/' + id, 'POST', { action, note })
  toast('审核结果已保存')
  await load()
}
</script>
<template>
  <div class="sheet manage">
    <div class="row space">
      <h2>管理后台</h2>
      <button class="outline" @click="load">刷新</button>
    </div>
    <div class="metrics">
      <span
        v-for="(v, k) in {
          用户: data.stats.users,
          文章: data.stats.articles,
          阅读: data.stats.views,
          待复核: data.stats.pending,
        }"
        :key="k"
        >{{ k }}<strong>{{ v }}</strong></span
      >
    </div>
    <p class="quiet">
      索引队列 {{ data.stats.jobs }}　待处理事件 {{ data.stats.backlog }}　Canal 事件 {{ data.cdc }}　补发
      {{ data.repairs }}　页面命中 {{ data.hits }}　加载 {{ data.loads }}
    </p>
    <div class="tabs row">
      <button
        v-for="(t, k) in { articles: '内容审核', users: '用户管理', audit: '处理记录' }"
        :key="k"
        :class="{ active: tab === k }"
        @click="
          () => {
            tab = k
            filter = ''
          }
        "
      >
        {{ t }}
      </button>
    </div>
    <div class="row adminSearch">
      <input v-if="tab !== 'audit'" placeholder="筛选文章或用户" v-model="filter" /><label
        v-if="tab === 'articles'"
        ><input type="checkbox" v-model="only" /> 仅看推广与反馈</label
      >
    </div>
    <div
      class="line"
      v-for="r in (data[tab] || []).filter(
        (x: Row) =>
          (!filter || JSON.stringify(x).includes(filter)) &&
          (tab !== 'articles' || !only || x.reports || x.risk >= 60),
      )"
      :key="r.id"
    >
      <template v-if="tab === 'articles'"
        ><div class="flex">
          <RouterLink :to="'/a/' + r.id">{{ r.title }}</RouterLink>
          <p class="quiet">
            {{ r.author }} · 风险 {{ r.risk }} ·
            {{ r.status === 'BLOCK' ? '下架' : folded(r) ? '折叠' : '正常' }} {{ r.reason }}
          </p>
          <p class="warn" v-if="r.reports">{{ r.reports }}</p>
        </div>
        <button v-for="op in ['ALLOW', 'FOLD', 'BLOCK']" :key="op" @click="review(r.id, op)">
          {{ labels[op] }}
        </button></template
      >
      <template v-else-if="tab === 'users'"
        ><span class="flex">{{ r.name }} · @{{ r.username }} · {{ r.role }}</span
        ><button v-if="r.role !== 'ADMIN'" @click="review(r.id, r.active ? 'DISABLE' : 'ENABLE')">
          {{ r.active ? '停用' : '启用' }}
        </button></template
      >
      <template v-else
        ><div>
          {{ labels[r.action] }} #{{ r.target }} · {{ r.note }}
          <p class="quiet">管理员 #{{ r.admin }} · {{ when(r.ts) }}</p>
        </div></template
      >
    </div>
  </div>
</template>
