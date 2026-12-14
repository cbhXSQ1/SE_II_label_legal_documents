<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { teacherApi } from '@/api'
import { describeLoadError } from '@/composables/useLoadState'

// “关系”是历史/导入数据中的别名，与“关系类型”等价，保留在可选项中避免编辑时类别丢失
const CATEGORIES = ['文本切割', '非命题要素', '命题要素', '关系类型', '关系', '嵌套结构', '论证图示']
const loading = ref(false)
const loadError = ref('')
const list = ref([])
const counts = ref({ materials: {}, questions: {} })
const materialRows = ref([])
const questionRows = ref([])
const dialogVisible = ref(false)
const form = reactive({ id: '', name: '', category: '', description: '', difficulty: '中' })

async function load() {
  loading.value = true
  try {
    const [p, m, q] = await Promise.all([
      teacherApi.points({ page: 1, size: 200 }),
      teacherApi.materials({ page: 1, size: 200 }),
      teacherApi.questions({ page: 1, size: 200 })
    ])
    loadError.value = ''
    list.value = p.records || []
    materialRows.value = m.records || []
    questionRows.value = q.records || []
    const materials = {}
    const questions = {}
    for (const item of m.records || []) {
      for (const pointId of item.pointIds || []) materials[pointId] = (materials[pointId] || 0) + 1
    }
    for (const item of q.records || []) {
      for (const pointId of item.pointIds || []) questions[pointId] = (questions[pointId] || 0) + 1
    }
    counts.value = { materials, questions }
  } catch (e) {
    loadError.value = describeLoadError(e, '知识点加载失败，请重试')
  } finally { loading.value = false }
}
function materialCount(row) { return counts.value.materials[row.pointId] || 0 }
function questionCount(row) { return counts.value.questions[row.pointId] || 0 }
function openCreate() { Object.assign(form, { id: '', name: '', category: '', description: '', difficulty: '中' }); dialogVisible.value = true }
function openEdit(row) { Object.assign(form, { id: row.pointId || row.id, name: row.name, category: row.category, description: row.description, difficulty: row.difficulty }); dialogVisible.value = true }
async function onSave() {
  const name = (form.name || '').trim()
  if (!name) { ElMessage.warning('知识点名称不能为空'); return }
  if (!form.category) { ElMessage.warning('请选择类别'); return }
  try {
    await teacherApi.savePoint({ ...form, name })
    ElMessage.success('已保存')
    dialogVisible.value = false
    load()
  } catch (e) {
    // 请求拦截器已提示具体错误，保持弹窗打开以便修改
  }
}
async function onDelete(row) {
  const materialNames = materialRows.value
    .filter((item) => (item.pointIds || []).includes(row.pointId))
    .map((item) => item.title)
  const questionNames = questionRows.value
    .filter((item) => (item.pointIds || []).includes(row.pointId))
    .map((item) => item.stem)
  const relation = [
    materialNames.length ? `学习材料 ${materialNames.length} 份（${materialNames.slice(0, 3).join('、')}${materialNames.length > 3 ? ' 等' : ''}）` : '',
    questionNames.length ? `题目 ${questionNames.length} 道（${questionNames.slice(0, 3).join('、')}${questionNames.length > 3 ? ' 等' : ''}）` : ''
  ].filter(Boolean).join('，')
  const message = relation
    ? `该知识点关联${relation}。删除知识点后这些关联关系会去掉，学习材料和题目保留。是否继续？`
    : '删除后关联的学习材料和题目保留，是否继续？'
  try { await ElMessageBox.confirm(message, '删除知识点', { type: 'warning' }) } catch (e) { return }
  await teacherApi.deletePoint({ id: row.pointId || row.id })
  ElMessage.success('已删除')
  await load()
}
onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head"><span class="title">知识点</span><el-button type="primary" @click="openCreate">新建知识点</el-button></div>
    </template>
    <el-alert v-if="loadError" type="error" :closable="false" show-icon :title="loadError" class="mb">
      <el-button link type="primary" @click="load">重试</el-button>
    </el-alert>
    <el-table v-if="!loadError" :data="list" empty-text="暂无知识点">
      <el-table-column prop="name" label="名称" min-width="140" />
      <el-table-column prop="category" label="类别" width="120" />
      <el-table-column prop="difficulty" label="难度" width="80" />
      <el-table-column label="关联材料" width="90">
        <template #default="{ row }">{{ materialCount(row) }}</template>
      </el-table-column>
      <el-table-column label="关联题目" width="90">
        <template #default="{ row }">{{ questionCount(row) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="140">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">修改</el-button>
          <el-button link type="danger" @click="onDelete(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="dialogVisible" :title="form.id ? '修改知识点' : '新建知识点'" width="480px">
    <el-form label-width="80px">
      <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
      <el-form-item label="类别">
        <el-select v-model="form.category" style="width: 100%;" placeholder="请选择类别">
          <el-option v-for="c in CATEGORIES" :key="c" :label="c" :value="c" />
        </el-select>
      </el-form-item>
      <el-form-item label="难度">
        <el-radio-group v-model="form.difficulty">
          <el-radio value="易">易</el-radio><el-radio value="中">中</el-radio><el-radio value="难">难</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="说明"><el-input v-model="form.description" type="textarea" :rows="3" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="dialogVisible = false">取消</el-button>
      <el-button type="primary" @click="onSave">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>.title { font-weight: 600; } .head { display: flex; justify-content: space-between; align-items: center; } .mb { margin-bottom: 12px; }</style>
