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
        <el-time-select v-model="startRef" start="08:00" step="00:30" end="21:30"
          :clearable="false" placeholder="开始时间" style="width:100%" @change="onStartChange" />
      </div>
      <div class="dtr-field">
        <label>结束时间</label>
        <el-time-select v-model="endRef" start="08:30" step="00:30" end="22:00"
          :clearable="false" placeholder="结束时间" style="width:100%" @change="emitVal" />
      </div>
    </div>
    <div v-if="valid" class="dtr-info">
      已选：<b>{{ displayStart }} ~ {{ displayEnd }}</b>，共 {{ durationText }}（营业时间每日 08:00–22:00）
    </div>
    <div v-else class="dtr-info warn">营业时间为每日 08:00–22:00，请选择当天营业时段，结束时间需晚于开始时间。</div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { fmtDate, fmtTime, combine, parseLocal, defaultRange } from '../utils/datetime'

const props = defineProps({ modelValue: { type: Array, default: () => [] } })
const emit = defineEmits(['update:modelValue'])

const dateRef = ref('')
const startRef = ref('')
const endRef = ref('')

function initFromValue(v) {
  if (v && v.length === 2 && v[0] && v[1]) {
    const s = parseLocal(v[0]), e = parseLocal(v[1])
    if (s && e) {
      dateRef.value = fmtDate(s)
      startRef.value = fmtTime(s).slice(0, 5)
      endRef.value = fmtTime(e).slice(0, 5)
      return
    }
  }
  const [start, end] = defaultRange(2)
  const s = parseLocal(start), e = parseLocal(end)
  dateRef.value = fmtDate(s)
  startRef.value = fmtTime(s).slice(0, 5)
  endRef.value = fmtTime(e).slice(0, 5)
}

function build() {
  if (!dateRef.value || !startRef.value || !endRef.value) return null
  if (startRef.value < '08:00' || endRef.value > '22:00' || endRef.value <= startRef.value) return null
  const start = combine(dateRef.value, startRef.value)
  const end = combine(dateRef.value, endRef.value)
  const s = parseLocal(start), e = parseLocal(end)
  if (!s || !e || e.getTime() <= s.getTime()) return null
  return { start, end, s, e }
}

const built = computed(() => build())
const valid = computed(() => !!built.value)
const displayStart = computed(() => built.value ? built.value.start.slice(0, 16) : '')
const displayEnd = computed(() => built.value ? built.value.end.slice(0, 16) : '')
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

function onStartChange() {
  if (startRef.value && endRef.value && endRef.value <= startRef.value) {
    const [h, m] = startRef.value.split(':').map(Number)
    const total = Math.min(h * 60 + m + 30, 22 * 60)
    endRef.value = String(Math.floor(total / 60)).padStart(2, '0') + ':' + String(total % 60).padStart(2, '0')
  }
  emitVal()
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
.dtr-info { margin-top: 10px; font-size: 12.5px; color: #47615c; background: #f3f9f8; border: 1px solid #dfeeeb; border-radius: 8px; padding: 7px 10px; line-height: 1.5; }
.dtr-info b { color: #14524c; }
.dtr-info.warn { color: #a44a2a; background: #fff6ef; border-color: #f3dccb; }
@media (max-width: 560px) {
  .dtr-row { grid-template-columns: 1fr 1fr; }
  .dtr-field:first-child { grid-column: 1 / -1; }
}
</style>
