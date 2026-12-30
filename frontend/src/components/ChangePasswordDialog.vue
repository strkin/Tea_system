<template>
  <el-dialog v-model="visible" title="修改登录密码" width="430px" align-center append-to-body @closed="reset">
    <el-form label-position="top" @submit.prevent="submit">
      <el-form-item label="原密码">
        <el-input v-model="form.oldPassword" type="password" show-password maxlength="20" placeholder="请输入当前登录密码" />
      </el-form-item>
      <el-form-item label="新密码">
        <el-input v-model="form.newPassword" type="password" show-password maxlength="20" placeholder="6~20 位新密码" />
      </el-form-item>
      <el-form-item label="确认新密码">
        <el-input v-model="form.confirm" type="password" show-password maxlength="20" placeholder="请再次输入新密码" @keyup.enter="submit" />
      </el-form-item>
    </el-form>
    <p class="pwd-tip">修改成功后，该账号在其他设备上的登录状态将全部失效，当前设备保持登录。</p>
    <template #footer>
      <el-button round :disabled="loading" @click="visible = false">取消</el-button>
      <el-button type="primary" round :loading="loading" @click="submit">确认修改</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import api from '../api'

const visible = defineModel({ type: Boolean, default: false })
const loading = ref(false)
const form = reactive({ oldPassword: '', newPassword: '', confirm: '' })

function reset() {
  form.oldPassword = ''
  form.newPassword = ''
  form.confirm = ''
  loading.value = false
}

async function submit() {
  if (loading.value) return
  if (!form.oldPassword) return ElMessage.warning('请输入原密码')
  if (!form.newPassword || form.newPassword.length < 6 || form.newPassword.length > 20) {
    return ElMessage.warning('新密码长度需为 6~20 位')
  }
  if (form.newPassword !== form.newPassword.trim()) return ElMessage.warning('新密码不能包含首尾空格')
  if (form.newPassword === form.oldPassword) return ElMessage.warning('新密码不能与原密码相同')
  if (form.newPassword !== form.confirm) return ElMessage.warning('两次输入的新密码不一致')
  loading.value = true
  try {
    const data = await api.post('/auth/change-password', {
      oldPassword: form.oldPassword,
      newPassword: form.newPassword
    })
    if (data?.token) localStorage.setItem('tea_token', data.token)
    ElMessage.success('密码修改成功')
    visible.value = false
  } catch (e) { /* 错误提示由 api 拦截器统一处理 */ } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.pwd-tip { margin: -4px 0 0; font-size: 12.5px; color: #7a8885; line-height: 1.7; }
</style>
