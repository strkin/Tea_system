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
        <el-button type="primary" size="large" style="width:100%;background:#14524c;border-color:#14524c" :loading="loading" @click="doLogin">登 录</el-button>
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
    ElMessage.success('欢迎，' + data.name)
    router.push(data.role === 'CUSTOMER' ? '/customer' : '/admin')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-bg { min-height: 100%; display: flex; align-items: center; justify-content: center; padding: 30px 16px;
  background: linear-gradient(135deg, #0d3a36 0%, #14524c 45%, #2f7a71 100%); }
.login-card { width: 400px; max-width: 100%; background: #fff; border-radius: 16px; padding: 34px 34px 26px; box-shadow: 0 18px 50px rgba(0,0,0,.25); }
.logo { width: 48px; height: 48px; border-radius: 12px; background: #14524c; color: #fff; font-size: 24px; font-weight: 700;
  display: flex; align-items: center; justify-content: center; margin-bottom: 14px; }
h1 { font-size: 21px; margin: 0 0 6px; color: #14524c; }
.sub { font-size: 12px; color: #7a8885; margin: 0 0 14px; }
.demo { margin-top: 18px; padding-top: 14px; border-top: 1px dashed #d7e6e3; }
.demo-title { font-size: 12px; color: #7a8885; margin-bottom: 8px; }
</style>
