import { computed, reactive, ref, watch } from 'vue'

/**
 * 前端列表分页组合式函数。
 * 用法：const pager = usePager(myListRef, 10)
 * 模板：v-for="row in pager.rows"；<AppPager v-model:page="pager.page" v-model:size="pager.size" :total="pager.total" />
 * 说明：列表数据变短或每页条数变化时自动把页码收敛到合法范围。
 */
export function usePager(listRef, initSize = 10) {
  const page = ref(1)
  const size = ref(initSize)
  const total = computed(() => (listRef && listRef.value ? listRef.value.length : 0))
  const rows = computed(() => {
    const arr = (listRef && listRef.value) || []
    const start = (page.value - 1) * size.value
    return arr.slice(start, start + size.value)
  })
  watch(total, n => {
    const max = Math.max(1, Math.ceil(n / size.value))
    if (page.value > max) page.value = max
  })
  watch(size, () => {
    const max = Math.max(1, Math.ceil(total.value / size.value))
    if (page.value > max) page.value = max
  })
  return reactive({ page, size, total, rows })
}
