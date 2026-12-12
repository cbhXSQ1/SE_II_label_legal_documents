<script setup>
import { useRoute, useRouter } from 'vue-router'

const route = useRoute()
const router = useRouter()

function goHome() {
  router.push('/')
}
</script>

<template>
  <el-card shadow="never" class="not-found">
    <el-result icon="warning" title="页面不存在" :sub-title="`没有找到 ${route.fullPath}，可能是链接已失效或地址输入有误。`">
      <template #extra>
        <el-button type="primary" @click="goHome">返回工作台</el-button>
      </template>
    </el-result>
  </el-card>
</template>

<style scoped>
.not-found { max-width: 720px; margin: 48px auto; }
</style>
