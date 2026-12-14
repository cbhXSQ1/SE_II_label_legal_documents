<script setup>
import { ref, onMounted } from 'vue'
import { adminApi } from '@/api'
import { useLoadState } from '@/composables/useLoadState'
import LoadError from '@/components/LoadError.vue'

const PAGE_SIZE = 20

const page = ref(1)
// 概览整体作为一次加载：失败时保留上次统计，不显示全 0
const {
  loading,
  data,
  error: loadError,
  warning: refreshWarning,
  run
} = useLoadState({ taskCount: 0, conflictCount: 0, tasks: [] })

function load() {
  return run(async ({ silent }) => {
    const result = await adminApi.overview({ page: page.value, size: PAGE_SIZE }, { silent })
    return {
      taskCount: result?.taskCount || 0,
      conflictCount: result?.conflictCount || 0,
      tasks: result?.tasks || []
    }
  })
}

function onPageChange(p) {
  page.value = p
  load()
}

onMounted(load)
</script>

<template>
  <div v-loading="loading">
    <LoadError
      v-if="loadError"
      :message="loadError"
      :retrying="loading"
      @retry="load"
    />
    <LoadError
      v-else-if="refreshWarning"
      variant="warning"
      :message="refreshWarning"
      :retrying="loading"
      retry-text="重新加载"
      @retry="load"
    />
    <template v-if="!loadError">
    <div class="stat-row">
      <div class="stat"><div class="num">{{ data.taskCount }}</div><div class="lbl">系统任务总数</div></div>
      <div class="stat">
        <div class="num red">{{ data.conflictCount }}</div>
        <div class="lbl">已裁定冲突总数</div>
      </div>
    </div>

    <el-card shadow="never">
      <template #header><span class="title">任务总体情况</span></template>
      <el-alert type="info" :closable="false" class="scope-tip">
        冲突数按当前轮已保存的裁定记录统计（不等于待裁定条数）；最终版本数表示已生成最终版本的文书数。
      </el-alert>
      <el-table :data="data.tasks" empty-text="暂无任务">
        <el-table-column prop="name" label="任务名称" min-width="220" show-overflow-tooltip />
        <el-table-column prop="publisher" label="发布人" width="110" show-overflow-tooltip />
        <el-table-column prop="deadline" label="截止时间" width="180" show-overflow-tooltip />
        <el-table-column prop="due" label="应完成" width="80" />
        <el-table-column prop="submitted" label="已提交" width="80" />
        <el-table-column prop="unsubmitted" label="未提交" width="80" />
        <el-table-column label="已裁定冲突" width="110">
          <template #header>
            <el-tooltip content="按当前轮已保存的裁定记录统计，待裁定条数请在任务裁定页查看" placement="top">
              <span>已裁定冲突</span>
            </el-tooltip>
          </template>
          <template #default="{ row }">{{ row.conflictCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="最终版本数" width="110">
          <template #header>
            <el-tooltip content="已生成最终版本的文书数量；任务完成最终确认后为已确认状态" placement="top">
              <span>最终版本数</span>
            </el-tooltip>
          </template>
          <template #default="{ row }">{{ row.confirmedCount ?? 0 }}</template>
        </el-table-column>
      </el-table>
      <div v-if="data.taskCount > PAGE_SIZE" class="pager">
        <el-pagination
          background
          layout="prev, pager, next, total"
          :current-page="page"
          :page-size="PAGE_SIZE"
          :total="data.taskCount"
          @current-change="onPageChange"
        />
      </div>
    </el-card>
    </template>
  </div>
</template>

<style scoped>
.stat-row { display: flex; gap: 24px; margin-bottom: 14px; }
.stat { background: #fff; border-radius: 8px; padding: 20px 28px; text-align: center; }
.num { font-size: 28px; font-weight: 700; }
.num.red { color: #f56c6c; }
.lbl { color: var(--faint); font-size: 12px; margin-top: 4px; }
.title { font-weight: 600; }
.scope-tip { margin-bottom: 10px; }
.pager { display: flex; justify-content: flex-end; margin-top: 14px; }
</style>
