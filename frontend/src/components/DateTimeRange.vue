<template>
  <div class="dtr">
    <div class="dtr-row">
      <div class="dtr-field">
        <label>日期</label>
        <el-date-picker v-model="dateRef" type="date" value-format="YYYY-MM-DD" format="YYYY-MM-DD"
          :clearable="false" placeholder="选择日期" style="width:100%" @change="emitVal" />
      </div>
      <div class="dtr-field">
        <label>开始时间</label>
        <el-time-select v-model="startRef" start="00:00" step="00:30" end="23:30"
          :clearable="false" placeholder="开始时间" style="width:100%" @change="emitVal" />
      </div>
      <div class="dtr-field">
        <label>结束时间 <span v-if="crossDay && valid" class="next-day">次日</span></label>
        <el-time-select v-model="endRef" start="00:00" step="00:30" end="23:30"
          :clearable="false" placeholder="结束时间" style="width:100%" @change="emitVal" />
      </div>
    </div>
    <div v-if="valid" class="dtr-info">
      已选：<b>{{ displayStart }} ~ {{ displayEnd }}</b>，共 {{ durationText }}
    </div>
    <div v-else class="dtr-info warn">结束时间不能与开始时间相同；若选择跨零点，结束时间自动按次日计算。</div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { fmtDate, fmtTime, nextSlot, combine, parseLocal } from '../utils/datetime'

const props = defineProps({ modelValue: { type: Array, default: () => [] } })
const emit = defineEmits(['update:modelValue'])

const dateRef = ref('')
const startRef = ref('')
const endRef = ref('')
const crossDay = ref(false)

function initFromValue(v) {
  if (v && v.length === 2 && v[0] && v[1]) {
    const s = parseLocal(v[0]), e = parseLocal(v[1])
    if (s && e) {
      dateRef.value = fmtDate(s)
      startRef.value = fmtTime(s).slice(0, 5)
      endRef.value = fmtTime(e).slice(0, 5)
      crossDay.value = fmtDate(e) > fmtDate(s)
      return
    }
  }
  const s = nextSlot()
  const e = new Date(s.getTime() + 2 * 3600000)
  dateRef.value = fmtDate(s)
  startRef.value = fmtTime(s).slice(0, 5)
  endRef.value = fmtTime(e).slice(0, 5)
  crossDay.value = fmtDate(e) > fmtDate(s)
}

function build() {
  if (!dateRef.value || !startRef.value || !endRef.value) return null
  const s = parseLocal(combine(dateRef.value, startRef.value))
  if (!s) return null
  const endDate = new Date(dateRef.value + 'T00:00:00')
  const endSame = parseLocal(combine(dateRef.value, endRef.value))
  let e = endSame
  let isNext = false
  if (endRef.value <= startRef.value) {
    endDate.setDate(endDate.getDate() + 1)
    e = parseLocal(combine(fmtDate(endDate), endRef.value))
    isNext = true
  }
  if (!e || e.getTime() <= s.getTime()) return null
  return { start: combine(dateRef.value, startRef.value), end: combine(fmtDate(e), endRef.value), s, e, isNext }
}

const built = computed(() => build())
const valid = computed(() => !!built.value)
const crossDayComputed = computed(() => built.value?.isNext || false)
watch(crossDayComputed, v => { crossDay.value = v })
const displayStart = computed(() => built.value ? built.value.start.slice(0, 16) : '')
const displayEnd = computed(() => built.value ? built.value.end.slice(0, 16) + (built.value.isNext ? '（次日）' : '') : '')
const durationText = computed(() => {
  if (!built.value) return ''
  const m = Math.round((built.value.e - built.value.s) / 60000)
  const h = Math.floor(m / 60), mm = m % 60
  return (h ? h + ' 小时' : '') + (mm ? mm + ' 分钟' : '')
})

function emitVal() {
  if (built.value) emit('update:modelValue', [built.value.start, built.value.end])
  else emit('update:modelValue', [])
}

watch(() => props.modelValue, v => {
  const cur = built.value
  if (cur && v && v.length === 2 && v[0] === cur.start && v[1] === cur.end) return
  if (v && v.length === 2 && v[0] && v[1]) initFromValue(v)
}, { deep: true })

onMounted(() => { initFromValue(props.modelValue); emitVal() })
</script>

<style scoped>
.dtr { width: 100%; }
.dtr-row { display: grid; grid-template-columns: 1.25fr 1fr 1fr; gap: 10px; }
.dtr-field { display: flex; flex-direction: column; gap: 5px; min-width: 0; }
.dtr-field label { font-size: 12px; color: #6b7a77; font-weight: 600; padding-left: 2px; }
.next-day { color: #c07a14; font-weight: 700; }
.dtr-info { margin-top: 10px; font-size: 12.5px; color: #47615c; background: #f3f9f8; border: 1px solid #dfeeeb; border-radius: 8px; padding: 7px 10px; line-height: 1.5; }
.dtr-info b { color: #14524c; }
.dtr-info.warn { color: #a44a2a; background: #fff6ef; border-color: #f3dccb; }
@media (max-width: 560px) {
  .dtr-row { grid-template-columns: 1fr 1fr; }
  .dtr-field:first-child { grid-column: 1 / -1; }
}
</style>
