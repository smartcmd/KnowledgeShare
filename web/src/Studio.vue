<script setup lang="ts">
import { onMounted, ref, computed } from 'vue'
import { api, go, when, toast, type Row } from './hub'
import { PenLine } from 'lucide-vue-next'
const data = ref<Row>({ items: [] }),
  tab = ref('LIVE')
const live = computed(() => data.value.items.filter((a: Row) => a.status === 'LIVE'))
const sum = (key: string) => live.value.reduce((a: number, r: Row) => a + r[key], 0)
async function load() {
  data.value = await api('/studio')
}
onMounted(load)
async function withdraw(id: number) {
  if (confirm('撤回后，文章将移至草稿箱。确定吗？')) {
    await api('/articles/' + id, 'DELETE')
    await load()
    toast('已撤回到草稿箱')
  }
}
</script>
<template>
  <div class="sheet manage">
    <div class="row space">
      <h2>创作中心</h2>
      <button class="primary" @click="go('/edit')"><PenLine :size="16" />写文章</button>
    </div>
    <div class="metrics">
      <span
        v-for="(v, k) in {
          阅读量: sum('views'),
          获赞: sum('likes'),
          被收藏: sum('saves'),
          粉丝: data.stats?.followers || 0,
        }"
        :key="k"
        >{{ k }}<strong>{{ v }}</strong></span
      >
    </div>
    <div class="tabs row">
      <button
        v-for="(t, k) in { LIVE: '已发布', DRAFT: '草稿箱', BLOCK: '已下架' }"
        :key="k"
        :class="{ active: tab === k }"
        @click="tab = k"
      >
        {{ t }}
      </button>
    </div>
    <div class="line" v-for="a in data.items.filter((x: Row) => x.status === tab)" :key="a.id">
      <div class="flex">
        <RouterLink :to="'/a/' + a.id">{{ a.title }}</RouterLink>
        <p class="quiet">{{ a.topic }} · {{ when(a.updated) }}更新</p>
      </div>
      <button v-if="tab !== 'BLOCK'" class="link" @click="go('/edit/' + a.id)">编辑</button
      ><button v-if="tab === 'LIVE'" @click="withdraw(a.id)">撤回</button>
    </div>
    <div class="empty" v-if="!data.items.some((a: Row) => a.status === tab)">这里还没有文章</div>
  </div>
</template>
