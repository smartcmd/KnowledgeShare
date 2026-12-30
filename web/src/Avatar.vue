<script setup lang="ts">
import { computed } from 'vue'
const props = defineProps<{ id: number }>()
const c = computed(
  () =>
    ['#c9d6ee', '#ffcf9c', '#f5d6ae', '#a8cdde', '#dcdfbb', '#f2bfa8', '#c8b8dc', '#9dd7bf'][props.id % 8],
)
const hair = computed(() => ['#583c35', '#2a3643', '#323834', '#191d2c', '#674434'][props.id % 5])
</script>
<template>
  <svg class="avatar" viewBox="0 0 48 48" aria-hidden="true">
    <circle cx="24" cy="24" r="24" :fill="c" />
    <path d="M4 48Q6 32 24 33T44 48" :fill="id % 2 ? '#245974' : '#ea7846'" />
    <path v-if="id % 2 === 0" :fill="hair" d="M9 36V20C7 0 40-2 38 21l3 15z" />
    <rect x="20" y="27" width="9" height="11" rx="4" fill="#e8aa76" />
    <ellipse cx="24" cy="21" rx="12" ry="13" fill="#ffdbad" />
    <path
      :fill="hair"
      :d="
        id % 3 === 0
          ? 'M10 21C7 0 39 2 38 20L29 13l-1 4-6-5-3 4z'
          : 'M11 25Q4 7 21 7Q43 3 36 25L33 15Q22 19 14 16Z'
      "
    />
    <g fill="#382d22">
      <circle cx="19" cy="22" r="1.2" />
      <circle cx="29" cy="22" r="1.2" />
    </g>
    <g fill="none" stroke="#50392f" stroke-width="1.2">
      <path d="M21 28q3 3 6 0" />
      <g v-if="id % 2">
        <circle cx="18" cy="22" r="4" />
        <circle cx="30" cy="22" r="4" />
        <path d="M22 22h4" />
      </g>
    </g>
  </svg>
</template>
