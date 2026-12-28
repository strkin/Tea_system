<template>
  <el-dialog :model-value="modelValue" title="账单明细" width="760px" @update:model-value="$emit('update:modelValue', $event)">
    <template v-if="bill">
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item label="账单号">{{ bill.billNo }}</el-descriptions-item>
        <el-descriptions-item label="顾客">{{ bill.memberName }}</el-descriptions-item>
        <el-descriptions-item label="包厢">{{ bill.roomName }}</el-descriptions-item>
        <el-descriptions-item label="核销时间">{{ bill.checkinTime }}</el-descriptions-item>
        <el-descriptions-item label="退厢时间">{{ bill.checkoutTime }}</el-descriptions-item>
        <el-descriptions-item label="使用时长">{{ bill.totalMinutes }} 分钟</el-descriptions-item>
      </el-descriptions>
      <el-table :data="bill.segments || []" size="small" border class="mt12">
        <el-table-column type="index" label="#" width="48" />
        <el-table-column label="计费项" width="110">
          <template #default="{ row }">{{ segType(row.segmentType) }}</template>
        </el-table-column>
        <el-table-column label="时段" min-width="190">
          <template #default="{ row }">
            <span v-if="row.segmentStart">{{ row.segmentStart }} ~ {{ row.segmentEnd }}</span>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="类型" width="70">
          <template #default="{ row }">{{ row.periodType === 1 ? '闲时' : row.periodType === 2 ? '忙时' : '—' }}</template>
        </el-table-column>
        <el-table-column label="时长(分)" width="86" align="right">
          <template #default="{ row }">{{ row.durationMinutes }}</template>
        </el-table-column>
        <el-table-column label="单价(元/时)" width="104" align="right">
          <template #default="{ row }">{{ row.unitPrice != null ? row.unitPrice : '—' }}</template>
        </el-table-column>
        <el-table-column label="金额(元)" width="100" align="right">
          <template #default="{ row }">{{ row.amount }}</template>
        </el-table-column>
      </el-table>
      <div class="sum">
        <div><span>原价</span><b>￥{{ bill.originalAmount }}</b></div>
        <div><span>会员折扣</span><b>-￥{{ bill.memberDiscount }}</b></div>
        <div v-if="Number(bill.couponDiscount) > 0"><span>优惠券</span><b>-￥{{ bill.couponDiscount }}</b></div>
        <div v-if="Number(bill.manualDiscount) > 0"><span>人工减免</span><b>-￥{{ bill.manualDiscount }}</b></div>
        <div><span>应付</span><b>￥{{ bill.payableAmount }}</b></div>
        <div><span>实付</span><b style="color:#14524c">￥{{ bill.paidAmount }}</b></div>
      </div>
      <p class="muted mt8">支付方式：{{ bill.payMethod === 2 ? '储值账户（优先扣赠送金额）' : bill.payMethod === 1 ? '在线支付（演示模拟）' : '—' }}
        <span v-if="bill.adjustReason">　减免原因：{{ bill.adjustReason }}</span>
      </p>
    </template>
  </el-dialog>
</template>

<script setup>
defineProps({ modelValue: Boolean, bill: Object })
defineEmits(['update:modelValue'])
function segType(t) {
  return { 1: '分时计价', 2: '包段抵扣', 3: '阶梯加收', 4: '起步价补差', 5: '换厢结转' }[t] || ('其他(' + t + ')')
}
</script>

<style scoped>
.sum { display: flex; justify-content: flex-end; gap: 26px; margin-top: 14px; font-size: 13px; color: #5b6663; flex-wrap: wrap; }
.sum b { color: #1e2523; font-size: 15px; margin-left: 6px; }
</style>
