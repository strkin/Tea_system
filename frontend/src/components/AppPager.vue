<template>
  <div v-if="visible" class="app-pager" :class="'align-' + align">
    <el-pagination
      background
      :size="narrow ? 'small' : 'default'"
      :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
      :total="total"
      :current-page="page"
      :page-size="size"
      :page-sizes="pageSizes"
      :pager-count="narrow ? 5 : 7"
      @current-change="$emit('update:page', $event)"
      @size-change="onSize" />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

const props = defineProps({
  total: { type: Number, default: 0 },
  page: { type: Number, default: 1 },
  size: { type: Number, default: 10 },
  pageSizes: { type: Array, default: () => [5, 10, 20, 50] },
  align: { type: String, default: 'right' },
  hideOnSingle: { type: Boolean, default: true }
})
const emit = defineEmits(['update:page', 'update:size'])

const narrow = ref(false)
let mq = null
const visible = computed(() => props.total > 0 && (!props.hideOnSingle || props.total > props.size))

function updateMedia() { narrow.value = !!mq && mq.matches }
function onSize(v) {
  emit('update:size', v)
  emit('update:page', 1)
}

onMounted(() => {
  if (typeof window !== 'undefined' && window.matchMedia) {
    mq = window.matchMedia('(max-width: 640px)')
    updateMedia()
    if (mq.addEventListener) mq.addEventListener('change', updateMedia)
    else if (mq.addListener) mq.addListener(updateMedia)
  }
})
onBeforeUnmount(() => {
  if (mq) {
    if (mq.removeEventListener) mq.removeEventListener('change', updateMedia)
    else if (mq.removeListener) mq.removeListener(updateMedia)
  }
})
</script>

<style scoped>
.app-pager { display: flex; justify-content: flex-end; margin-top: 12px; }
.app-pager.align-left { justify-content: flex-start; }
.app-pager.align-center { justify-content: center; }
.app-pager :deep(.el-pagination) { flex-wrap: wrap; row-gap: 6px; }
</style>
