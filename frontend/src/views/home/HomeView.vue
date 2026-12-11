<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/store/auth'
import { taskApi } from '@/api'
import { navFor } from '@/utils/nav'
import { presentTasks } from '@/utils/taskPresentation'

const auth = useAuthStore()
const router = useRouter()

const isTaskRole = ['ANNOTATOR', 'ARBITER', 'TASK_MANAGER'].includes(auth.identity)
const tasks = ref([])
const loading = ref(false)
const quickLinks = computed(() => navFor(auth.identity).filter((n) => n.path !== '/'))
// 状态、轮次、我的提交、允许动作统一由 presenter 推导
const rows = computed(() => presentTasks(tasks.value, { identity: auth.identity }))

function openTask(row) {
  if (!row.entry?.path) return
  router.push({ path: row.entry.path, query: row.entry.query })
}

onMounted(async () => {
  if (isTaskRole) {
    loading.value = true
    try { tasks.value = (await taskApi.myTasks()).tasks || [] } catch (e) { /* 拦截器已提示 */ }
    finally { loading.value = false }
  }
})
</script>

<template>
  <div>
    <div class="welcome">
      <div>
        <div class="hello">{{ auth.name }}，你好</div>
        <div class="sub">当前身份：{{ auth.systemName }} · {{ auth.identityName }}</div>
      </div>
    </div>

    <!-- 任务类角色：展示任务列表 -->
    <el-card v-if="isTaskRole" shadow="never" v-loading="loading">
      <template #header>
        <span style="font-weight:600">
          {{ auth.identity === 'ARBITER' ? '分配给我的任务' : auth.identity === 'TASK_MANAGER' ? '我创建的任务' : '分配给我的任务' }}
        </span>
      </template>
      <el-table :data="rows" empty-text="暂无任务">
        <el-table-column prop="name" label="任务名称" min-width="180" />
        <el-table-column label="文书" min-width="180">
          <template #default="{ row }">
            <el-tooltip v-if="row.documentText.length > 18" :content="row.documentText" placement="top">
              <span class="ellipsis">{{ row.documentText }}</span>
            </el-tooltip>
            <span v-else>{{ row.documentText }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="guide" label="指南版本" width="90" />
        <el-table-column label="截止时间" width="190">
          <template #default="{ row }">
            <div>{{ row.deadline || '—' }}</div>
            <div v-if="row.showCountdown && row.deadline" class="due-extra" :class="{ overdue: row.overdue }">
              {{ row.remainingText }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="当前轮次" width="110">
          <template #default="{ row }">{{ row.currentRoundLabel }}</template>
        </el-table-column>
        <el-table-column v-if="auth.identity === 'ANNOTATOR'" label="我的提交" width="110">
          <template #default="{ row }">
            <el-tag :type="row.mySubmissionTag" size="small">{{ row.mySubmissionLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标注员" min-width="120">
          <template #default="{ row }">{{ (row.raw.annotators || []).join('、') || '—' }}</template>
        </el-table-column>
        <el-table-column label="仲裁员" width="90">
          <template #default="{ row }">{{ row.raw.arbiter || '—' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="row.statusTag" size="small">{{ row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.entry"
              type="primary"
              size="small"
              :plain="row.entry.label === '查看进度'"
              @click="openTask(row)"
            >
              {{ row.entry.label }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 其他角色：快捷入口 -->
    <div v-else class="quick-grid">
      <el-card v-for="n in quickLinks" :key="n.path" shadow="hover" class="quick-card" @click="router.push(n.path)">
        <div class="quick-title">{{ n.title }}</div>
      </el-card>
      <el-empty v-if="quickLinks.length === 0" description="暂无可用功能入口" />
    </div>
  </div>
</template>

<style scoped>
.welcome { background: #fff; border-radius: 8px; padding: 20px; margin-bottom: 16px; }
.hello { font-size: 20px; font-weight: 700; }
.sub { color: #909399; margin-top: 4px; }
.due-extra { color: #909399; font-size: 12px; margin-top: 2px; }
.due-extra.overdue { color: #f56c6c; }
.ellipsis { display: inline-block; max-width: 170px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
.quick-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(180px, 1fr)); gap: 14px; }
.quick-card { cursor: pointer; }
.quick-title { font-weight: 600; font-size: 15px; }
</style>
