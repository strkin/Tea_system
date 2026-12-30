<template>
  <div class="dsf">
    <el-date-picker v-model="date" type="date" value-format="YYYY-MM-DD" format="YYYY-MM-DD"
      placeholder="选择某一天" clearable style="width:150px" @change="onDateChange" />
    <el-time-select v-model="start" start="08:00" step="00:30" end="21:30"
      placeholder="开始时间" :disabled="!date" clearable style="width:132px" @change="onStartChange" />
    <span class="dsf-sep">至</span>
    <el-time-select v-model="end" start="08:30" step="00:30" end="22:00"
      placeholder="结束时间" :disabled="!date" clearable style="width:132px" @change="emitVal" />
  </div>
</template>

<script setup>
import { ref, watch } from 'vue'

const model = defineModel({ type: Object, default: () => ({ date: '', start: '', end: '' }) })
const date = ref('')
const start = ref('')
const end = ref('')

function emitVal() {
  model.value = {
    date: date.value || '',
    start: date.value ? (start.value || '') : '',
    end: date.value ? (end.value || '') : ''
  }
}

function onDateChange(v) {
  if (!v) {
    date.value = ''
    start.value = ''
    end.value = ''
    emitVal()
    return
  }
  // 先选具体某一天，默认带出当天完整营业时段，可按需调整为更细的时间段
  start.value = '08:00'
  end.value = '22:00'
  emitVal()
}

function onStartChange() {
  if (start.value && end.value && end.value <= start.value) {
    const [h, m] = start.value.split(':').map(Number)
    const total = Math.min(h * 60 + m + 30, 22 * 60)
    end.value = String(Math.floor(total / 60)).padStart(2, '0') + ':' + String(total % 60).padStart(2, '0')
  }
  emitVal()
}

watch(() => model.value, v => {
  const next = { date: v?.date || '', start: v?.start || '', end: v?.end || '' }
  if (date.value === next.date && start.value === next.start && end.value === next.end) return
  date.value = next.date
  start.value = next.start
  end.value = next.end
}, { deep: true, immediate: true })
</script>

<style scoped>
.dsf { display: inline-flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.dsf-sep { color: #93a19e; font-size: 12px; }
</style>
