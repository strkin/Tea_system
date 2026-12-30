<template>
  <div class="stepper">
    <!-- 第一步 -->
    <div class="card step-card">
      <div class="step-head">
        <span class="step-no">1</span>
        <div>
          <h3>选择到店日期和时间</h3>
          <p class="muted">先选日期，再分别选择开始与结束时间（30 分钟为单位）；跨零点会自动按次日计算。</p>
        </div>
      </div>
      <DateTimeRange v-model="rangeProxy" />
      <div class="quick-row">
        <span class="quick-label">快捷选择</span>
        <el-button v-for="q in quickList" :key="q.label" size="small" round @click="applyQuick(q)">{{ q.label }}</el-button>
      </div>
      <el-button type="primary" size="large" class="search-btn" :loading="loading" @click="$emit('search')">
        查询可订包厢
      </el-button>
    </div>

    <!-- 第二步 -->
    <div class="card step-card">
      <div class="step-head">
        <span class="step-no">2</span>
        <div>
          <h3>选择包厢</h3>
          <p class="muted">按所选时段实时判断空房，先订先得；点击包厢查看价格并预订。</p>
        </div>
      </div>

      <div v-if="!searched" class="step-empty">
        <div class="empty-ico">茶</div>
        <p>选好日期和时间后，点击上方“查询可订包厢”</p>
      </div>
      <div v-else-if="!rooms.length" class="step-empty">
        <div class="empty-ico warn">满</div>
        <p>这个时段没有空闲包厢了，换一个时间试试吧</p>
      </div>
      <div v-else class="pick-grid">
        <div v-for="r in rooms" :key="r.id" class="pick-card" :class="{ recommended: recommendedIds.includes(r.id) }" @click="$emit('select', r)">
          <div class="pick-top">
            <b>{{ r.roomName }}<span v-if="recommendedIds.includes(r.id)" class="rec-pill">为你推荐</span></b>
            <el-tag size="small" effect="plain" type="success">{{ r.roomType }}</el-tag>
          </div>
          <div class="pick-meta">可坐 {{ r.capacity }} 人</div>
          <div class="pick-equip">{{ r.equipment || '茶桌、茶具、空调' }}</div>
          <div class="pick-foot">
            <span class="muted">查看价格并预订</span>
            <span class="pick-go">预订 ›</span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import DateTimeRange from './DateTimeRange.vue'
import { fmtDate, fmtTime, nextSlot } from '../utils/datetime'

const props = defineProps({
  modelValue: { type: Array, default: () => [] },
  rooms: { type: Array, default: () => [] },
  loading: Boolean,
  searched: Boolean,
  recommendedIds: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue', 'search', 'select'])

const rangeProxy = computed({
  get: () => props.modelValue,
  set: v => emit('update:modelValue', v)
})

function rangeOf(startDate, sh, sm, hours) {
  const s = new Date(startDate)
  s.setHours(sh, sm, 0, 0)
  const e = new Date(s.getTime() + hours * 3600000)
  return [`${fmtDate(s)} ${fmtTime(s, true)}`, `${fmtDate(e)} ${fmtTime(e, true)}`]
}

const quickList = computed(() => {
  const ns = nextSlot()
  const laterEnd = new Date(ns.getTime() + 2 * 3600000)
  const tomorrow = new Date()
  tomorrow.setDate(tomorrow.getDate() + 1)
  const after = new Date(tomorrow)
  after.setDate(after.getDate() + 1)
  const date2 = fmtDate(tomorrow)
  return [
    { label: '今天稍后 2 小时', range: [`${fmtDate(ns)} ${fmtTime(ns, true)}`, `${fmtDate(laterEnd)} ${fmtTime(laterEnd, true)}`] },
    { label: '明天下午 14:00-16:00', range: rangeOf(tomorrow, 14, 0, 2) },
    { label: '明天晚上 19:00-21:00', range: rangeOf(tomorrow, 19, 0, 2) }
  ]
})

function applyQuick(q) {
  emit('update:modelValue', [...q.range])
}
</script>

<style scoped>
.stepper { display: flex; flex-direction: column; gap: 14px; }
.step-card { margin-bottom: 0; padding: 20px 22px; }
.step-head { display: flex; gap: 12px; align-items: flex-start; margin-bottom: 14px; }
.step-no { flex: none; width: 30px; height: 30px; border-radius: 50%; background: #14524c; color: #fff; font-weight: 700;
  display: flex; align-items: center; justify-content: center; font-size: 14px; margin-top: 1px; }
.step-head h3 { margin: 0; font-size: 16px; color: #123f3a; }
.step-head p { margin: 4px 0 0; line-height: 1.6; }
.quick-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 12px; }
.quick-label { font-size: 12px; color: #7a8885; }
.search-btn { width: 100%; margin-top: 14px; height: 44px; font-size: 15px; border-radius: 10px; }
.pick-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 12px; }
.pick-card { border: 1px solid #d9e8e5; border-radius: 12px; padding: 14px 14px 12px; background: #fbfdfd; cursor: pointer;
  transition: all .18s ease; display: flex; flex-direction: column; }
.pick-card:hover { border-color: #2f7a71; box-shadow: 0 6px 18px rgba(20, 82, 76, .12); transform: translateY(-2px); }
.pick-card.recommended { border-color: #7cc4b6; background: linear-gradient(180deg, #f1faf7, #ffffff); }
.rec-pill { display: inline-block; margin-left: 6px; padding: 1px 6px; border-radius: 8px; background: #2f9a86; color: #fff; font-size: 10.5px; font-weight: 700; vertical-align: middle; white-space: nowrap; }
.pick-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.pick-top b { font-size: 16px; color: #14524c; }
.pick-meta { font-size: 13px; color: #3c4a47; margin-top: 8px; }
.pick-equip { font-size: 12px; color: #7a8885; margin-top: 4px; line-height: 1.6; flex: 1; }
.pick-foot { display: flex; justify-content: space-between; align-items: center; margin-top: 10px; padding-top: 9px; border-top: 1px dashed #e0ecea; font-size: 12.5px; }
.pick-go { color: #14524c; font-weight: 700; }
.step-empty { text-align: center; padding: 26px 10px 18px; color: #7a8885; }
.step-empty p { margin: 10px 0 0; font-size: 13px; }
.empty-ico { width: 46px; height: 46px; border-radius: 50%; background: #e8f3f1; color: #14524c; font-weight: 700; font-size: 18px;
  display: flex; align-items: center; justify-content: center; margin: 0 auto; }
.empty-ico.warn { background: #fff3e4; color: #b7751a; }
@media (max-width: 768px) {
  .step-card { padding: 16px 14px; }
  .step-head h3 { font-size: 15px; }
  .pick-grid { grid-template-columns: 1fr 1fr; gap: 10px; }
  .pick-card { padding: 12px; }
  .pick-foot .muted { display: none; }
}
@media (max-width: 420px) {
  .pick-grid { grid-template-columns: 1fr; }
}
</style>
