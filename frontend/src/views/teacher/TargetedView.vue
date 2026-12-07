<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { teacherApi } from '@/api'

const loading = ref(false)
const points = ref([])
const questions = ref([])
const classes = ref([])
const form = reactive({ name: '', description: '', deadline: '', classId: '', questionIds: [] })

async function loadClasses() {
  try {
    classes.value = (await teacherApi.classes()) || []
    if (!form.classId && classes.value.length) form.classId = classes.value[0].classId
  } catch (e) { /* 拦截器已提示 */ }
}
async function load() {
  loading.value = true
  try {
    const params = {}
    if (form.classId) params.classId = form.classId
    const r = await teacherApi.targeted(params)
    points.value = r.points || []
    questions.value = r.questions || []
  } catch (e) { /* 拦截器已提示 */ } finally { loading.value = false }
}
async function onPublish() {
  if (!form.classId) { ElMessage.warning('请选择班级'); return }
  if (form.questionIds.length === 0) { ElMessage.warning('请选择题目'); return }
  if (!form.deadline) { ElMessage.warning('请选择截止时间'); return }
  await teacherApi.saveExercise({
    name: form.name || '针对性练习',
    description: form.description,
    deadline: form.deadline,
    allowRedo: true,
    guideVersion: 'v1.2',
    classId: form.classId,
    questionIds: form.questionIds,
    publish: true
  })
  ElMessage.success('针对性练习已发布')
}
onMounted(async () => {
  await loadClasses()
  await load()
})
</script>

<template>
  <div v-loading="loading">
    <el-card shadow="never" class="mb">
      <template #header><span class="title">薄弱知识点（按最好成绩升序）</span></template>
      <el-form inline>
        <el-form-item label="班级">
          <el-select v-model="form.classId" style="width: 180px;" @change="load">
            <el-option v-for="c in classes" :key="c.classId" :label="c.name || c.classCode" :value="c.classId" />
          </el-select>
        </el-form-item>
      </el-form>
      <div v-if="points.length === 0" class="hint">当前知识点成绩都在薄弱阈值以上</div>
      <div v-else>
        <el-tag v-for="p in points" :key="p.pointId" type="danger" class="mr">
          {{ p.pointId }}（{{ p.bestScore }} 分）
        </el-tag>
      </div>
    </el-card>

    <el-card shadow="never">
      <template #header><span class="title">从本班题目池选择题目</span></template>
      <el-checkbox-group v-model="form.questionIds" class="qlist">
        <el-checkbox v-for="q in questions" :key="q.questionId || q.id" :value="q.questionId || q.id">{{ q.questionId || q.id }} · {{ q.stem }}</el-checkbox>
      </el-checkbox-group>
      <el-divider />
      <el-form inline>
        <el-form-item label="任务名称"><el-input v-model="form.name" placeholder="针对性练习" /></el-form-item>
        <el-form-item label="截止时间"><el-date-picker v-model="form.deadline" type="datetime" value-format="YYYY-MM-DD HH:mm:ss" /></el-form-item>
        <el-form-item><el-button type="primary" @click="onPublish">发布针对性练习</el-button></el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<style scoped>.title { font-weight: 600; } .mb { margin-bottom: 14px; } .red { color: #f56c6c; } .qlist { display: flex; flex-direction: column; gap: 8px; }</style>
