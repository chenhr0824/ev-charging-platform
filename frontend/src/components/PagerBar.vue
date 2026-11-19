<script setup>
import { computed } from 'vue'

const props = defineProps({
  total: { type: Number, default: 0 },
  page: { type: Number, default: 1 },
  pageSize: { type: Number, default: 10 }
})
const emit = defineEmits(['change'])

const pageCount = computed(() => Math.max(1, Math.ceil(props.total / props.pageSize)))
const pages = computed(() => {
  const count = pageCount.value
  const size = Math.min(5, count)
  const start = Math.max(1, Math.min(props.page - 2, count - size + 1))
  return Array.from({ length: size }, (_, index) => start + index)
})

function go(page) {
  const target = Math.min(pageCount.value, Math.max(1, page))
  if (target !== props.page) emit('change', target)
}
</script>

<template>
  <div class="pager">
    <span>共 {{ total }} 条 · 第 {{ page }} / {{ pageCount }} 页</span>
    <div class="pager-btns">
      <button class="btn btn-sm" type="button" :disabled="page <= 1" @click="go(page - 1)">上一页</button>
      <button v-for="item in pages" :key="item" class="btn btn-sm" :class="{ 'is-current': item === page }"
        type="button" :aria-current="item === page ? 'page' : undefined" @click="go(item)">{{ item }}</button>
      <button class="btn btn-sm" type="button" :disabled="page >= pageCount" @click="go(page + 1)">下一页</button>
    </div>
  </div>
</template>
