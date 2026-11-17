<script setup>
import { onMounted, ref } from 'vue'
import { ElButton } from 'element-plus'
import 'element-plus/es/components/button/style/css'
import http from '../api/http.js'

const checking = ref(false)
const message = ref('正在检查连接…')

async function checkConnection() {
  checking.value = true
  try {
    const { data } = await http.get('/health')
    message.value = data.code === 'OK' && data.data?.database === 'UP'
      ? '后端已响应，数据库查询成功。'
      : '收到的响应格式异常，请检查 /api 的代理目标。'
  } catch (error) {
    message.value = error.response?.status === 503
      ? '后端已响应，数据库连接失败。请检查本机 MySQL 和连接配置。'
      : '接口请求失败。请检查后端是否已启动，以及 Vite 的代理配置。'
  } finally {
    checking.value = false
  }
}

onMounted(checkConnection)
</script>

<template>
  <h1>充电桩运营服务平台</h1>
  <section>
    <h2>开发环境联调</h2>
    <p role="status" aria-live="polite">{{ message }}</p>
    <ElButton type="primary" :loading="checking" @click="checkConnection">检查连接</ElButton>
  </section>
</template>
