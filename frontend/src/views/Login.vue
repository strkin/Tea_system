<template>
  <div class="login-bg">
    <div class="login-card">
      <div class="logo">茶</div>
      <h1>共享茶室包厢计时收费系统</h1>
      <p class="sub">订厢 · 核销 · 计时计费 · 续时换厢 · 储值存茶</p>
      <el-form :model="form" @submit.prevent="doLogin" label-position="top" class="mt12">
        <el-form-item label="账号">
          <el-input v-model="form.account" placeholder="员工账号 / 会员手机号" size="large" clearable />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="form.password" type="password" placeholder="请输入密码" size="large" show-password @keyup.enter="doLogin" />
        </el-form-item>
        <el-button type="primary" size="large" class="login-btn" :loading="loading" @click="doLogin">登 录</el-button>
      </el-form>
      <div class="demo">
        <div class="demo-title">演示账号（密码均为 123456）</div>
        <div class="flex">
          <el-button size="small" @click="fill('manager')">店长 manager</el-button>
          <el-button size="small" @click="fill('clerk')">店员 clerk</el-button>
          <el-button size="small" @click="fill('13800000001')">顾客 13800000001</el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import api from '../api'

const router = useRouter()
const form = reactive({ account: '', password: '' })
const loading = ref(false)

function fill(account) {
  form.account = account
  form.password = '123456'
}

async function doLogin() {
  if (!form.account || !form.password) return ElMessage.warning('请输入账号和密码')
  loading.value = true
  try {
    const data = await api.post('/auth/login', form)
    localStorage.setItem('tea_token', data.token)
    localStorage.setItem('tea_role', data.role)
    localStorage.setItem('tea_name', data.name)
    localStorage.setItem('tea_member_id', data.memberId || '')
    localStorage.setItem('tea_user_id', data.userId || '')
    ElMessage.success('欢迎，' + data.name)
    router.push(data.role === 'CUSTOMER' ? '/customer' : data.role === 'CUSTOMER_SERVICE' ? '/admin/messages' : '/admin')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-bg { width: 100%; min-height: 100vh; min-height: 100dvh; height: 100vh; height: 100dvh;
  display: flex; align-items: center; justify-content: center; padding: 32px 16px; overflow: auto;
  background: linear-gradient(135deg, #0d3a36 0%, #14524c 45%, #2f7a71 100%);
  background-attachment: fixed; }
.login-card { width: 480px; max-width: 100%; background: #fff; border-radius: 18px; padding: 46px 46px 36px; box-shadow: 0 22px 60px rgba(0, 0, 0, .28); }
.logo { width: 62px; height: 62px; border-radius: 16px; background: #14524c; color: #fff; font-size: 31px; font-weight: 700;
  display: flex; align-items: center; justify-content: center; margin-bottom: 18px; }
h1 { font-size: 26px; line-height: 1.35; margin: 0 0 8px; color: #14524c; letter-spacing: .5px; }
.sub { font-size: 13.5px; color: #7a8885; margin: 0 0 18px; line-height: 1.6; }
.mt12 { margin-top: 16px; }
.login-card :deep(.el-form-item) { margin-bottom: 20px; }
.login-card :deep(.el-form-item__label) { font-size: 14px; padding-bottom: 6px; }
.login-card :deep(.el-input--large .el-input__wrapper) { padding: 4px 14px; }
.login-card :deep(.el-input--large .el-input__inner) { height: 42px; font-size: 15px; }
.login-btn { width: 100%; height: 48px; font-size: 17px; letter-spacing: 3px; margin-top: 6px;
  background: #14524c; border-color: #14524c; border-radius: 10px; }
.login-btn:hover, .login-btn:focus { background: #0d3a36; border-color: #0d3a36; }
.demo { margin-top: 24px; padding-top: 18px; border-top: 1px dashed #d7e6e3; }
.demo-title { font-size: 13px; color: #7a8885; margin-bottom: 10px; }
.demo .el-button { font-size: 13px; height: 32px; padding: 0 14px; }
@media (max-width: 520px) {
  .login-bg { padding: 20px 14px; }
  .login-card { width: 100%; padding: 32px 24px 28px; border-radius: 16px; }
  .logo { width: 52px; height: 52px; font-size: 26px; margin-bottom: 14px; }
  h1 { font-size: 22px; }
  .sub { font-size: 12.5px; margin-bottom: 14px; }
}
</style>
