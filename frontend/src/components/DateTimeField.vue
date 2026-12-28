<template>
  <div class="dtf">
    <el-date-picker v-model="dateRef" type="date" value-format="YYYY-MM-DD" format="YYYY-MM-DD"
      :clearable="false" placeholder="选择日期" style="flex:1.15;min-width:120px" @change="emitVal" />
    <el-time-picker v-model="timeRef" value-format="HH:mm:ss" format="HH:mm"
      :clearable="false" placeholder="选择时间" style="flex:1;min-width:104px" @change="emitVal" />
  </div>
</template>

<script setup>
import { ref, watch, onMounted } from 'vue'
import { parseLocal, fmtDate, fmtTime } from '../utils/datetime'

const props = defineProps({ modelValue: { type: String, default: '' } })
const emit = defineEmits(['update:modelValue'])
const dateRef = ref('')
const timeRef = ref('')

function init(v) {
  const d = parseLocal(v) || new Date()
  dateRef.value = fmtDate(d)
  timeRef.value = fmtTime(d, true)
}
function emitVal() {
  if (dateRef.value && timeRef.value) emit('update:modelValue', `${dateRef.value} ${timeRef.value}`)
  else emit('update:modelValue', '')
}
watch(() => props.modelValue, v => {
  if (!v) return
  if (`${dateRef.value} ${timeRef.value}` === v) return
  init(v)
})
onMounted(() => { if (!dateRef.value) init(props.modelValue); emitVal() })
</script>

<style scoped>
.dtf { display: flex; gap: 8px; width: 100%; flex-wrap: nowrap; }
@media (max-width: 480px) { .dtf { flex-wrap: wrap; } .dtf > * { flex: 1 1 100% !important; } }
</style>
