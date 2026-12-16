<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { aiApi } from '@/api'
import { useAuthStore } from '@/store/auth'

const auth = useAuthStore()
const isAdmin = computed(() => auth.identity === 'ADMIN')
const loading = ref(false)
const saving = ref(false)
const providers = ref([])
const preference = ref(null)
const globalDefaultProviderId = ref('')
const visible = ref(false)
const testingId = ref('')
const form = reactive({
  providerId: '', name: '', adapterType: 'DEEPSEEK', baseUrl: 'https://api.deepseek.com',
  apiKey: '', modelsText: '', defaultModel: '', enabled: true, global: false,
  globalDefault: false, extraConfigJson: ''
})

const preferenceForm = reactive({ providerId: '', model: '' })
const preferenceProviders = computed(() => providers.value.filter((p) => p.enabled))
const preferenceModels = computed(() => {
  const hit = providers.value.find((p) => p.providerId === preferenceForm.providerId)
  return hit?.models?.length ? hit.models : (hit?.defaultModel ? [hit.defaultModel] : [])
})

const ADAPTERS = [
  { value: 'DEEPSEEK', label: 'DeepSeek 官方' },
  { value: 'OPENCODE', label: 'OpenCode Go 中转' },
  { value: 'OPENAI_COMPAT', label: 'OpenAI 兼容' }
]

function adapterLabel(code) {
  const key = String(code || '').trim().toUpperCase()
  return ADAPTERS.find((item) => item.value === key)?.label || key || '—'
}

function modelsText(provider) {
  return Array.isArray(provider.models) ? provider.models.join('\n') : ''
}

async function load() {
  loading.value = true
  try {
    const data = await aiApi.providers()
    providers.value = data?.providers || []
    preference.value = data?.preference || null
    globalDefaultProviderId.value = data?.globalDefaultProviderId || ''
    preferenceForm.providerId = preference.value?.providerId || preference.value?.resolvedProviderId || ''
    preferenceForm.model = preference.value?.model || preference.value?.resolvedModel || ''
  } catch (e) {
    ElMessage.error(e?.message || 'AI 供应商加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate(global = false) {
  Object.assign(form, {
    providerId: '', name: '', adapterType: 'DEEPSEEK', baseUrl: 'https://api.deepseek.com',
    apiKey: '', modelsText: '', defaultModel: '', enabled: true, global: isAdmin.value && global,
    globalDefault: false, extraConfigJson: ''
  })
  visible.value = true
}

function openEdit(provider) {
  Object.assign(form, {
    providerId: provider.providerId || '',
    name: provider.name || '',
    adapterType: provider.adapterType || 'DEEPSEEK',
    baseUrl: provider.baseUrl || '',
    apiKey: '',
    modelsText: modelsText(provider),
    defaultModel: provider.defaultModel || '',
    enabled: provider.enabled !== false,
    global: provider.scope === 'GLOBAL',
    globalDefault: !!provider.globalDefault,
    extraConfigJson: provider.extraConfigJson || ''
  })
  visible.value = true
}

async function save() {
  if (!form.name.trim() || !form.baseUrl.trim()) { ElMessage.warning('请填写名称和 Base URL'); return }
  if (!form.providerId && !form.apiKey.trim()) { ElMessage.warning('新建供应商请填写 API Key'); return }
  const models = form.modelsText.split(/[\n,，]+/).map((x) => x.trim()).filter(Boolean)
  const defaultModel = form.defaultModel.trim() || models[0] || ''
  if (!defaultModel) { ElMessage.warning('请填写默认模型'); return }
  saving.value = true
  try {
    await aiApi.saveProvider({
      providerId: form.providerId || null,
      name: form.name.trim(),
      adapterType: form.adapterType,
      baseUrl: form.baseUrl.trim(),
      apiKey: form.apiKey.trim() || null,
      models: models.length ? models : [defaultModel],
      defaultModel,
      enabled: form.enabled,
      global: form.global,
      globalDefault: form.global && form.globalDefault,
      extraConfigJson: form.extraConfigJson.trim() || null
    })
    ElMessage.success('AI 供应商已保存')
    visible.value = false
    await load()
  } catch (e) {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

async function test(provider) {
  testingId.value = provider.providerId
  try {
    const result = await aiApi.testProvider(provider.providerId)
    if (result?.ok) {
      ElMessage.success(result.message || '连接成功')
      if (result.models?.length) {
        // 将真实可用模型写回当前编辑表单，便于用户选择
        if (form.providerId === provider.providerId) {
          form.modelsText = result.models.join('\n')
          if (!form.defaultModel) form.defaultModel = result.models[0]
        }
      }
    } else {
      ElMessage.error(result?.message || '连接失败')
    }
  } catch (e) {
    ElMessage.error(e?.message || '连接失败')
  } finally {
    testingId.value = ''
  }
}

async function remove(provider) {
  try {
    await ElMessageBox.confirm(`删除 AI 供应商“${provider.name}”？`, '删除供应商', { type: 'warning' })
  } catch (e) { return }
  try {
    await aiApi.deleteProvider(provider.providerId)
    ElMessage.success('已删除')
    await load()
  } catch (e) { /* 拦截器提示 */ }
}

async function savePreference() {
  try {
    const result = await aiApi.savePreference({
      providerId: preferenceForm.providerId || null,
      model: preferenceForm.model || null
    })
    preference.value = result
    ElMessage.success('默认模型已保存')
  } catch (e) { /* 拦截器提示 */ }
}

function onPreferenceProviderChange() {
  const hit = providers.value.find((p) => p.providerId === preferenceForm.providerId)
  preferenceForm.model = hit?.defaultModel || hit?.models?.[0] || ''
}

onMounted(load)
</script>

<template>
  <el-card shadow="never" v-loading="loading">
    <template #header>
      <div class="head">
        <div>
          <div class="title">AI 供应商</div>
          <div class="subtitle">个人供应商只影响自己；管理员可维护全局供应商/全局默认。个人配置优先于全局默认，不会被管理员覆盖。</div>
        </div>
        <div class="actions">
          <el-button size="small" @click="openCreate(false)">新建个人供应商</el-button>
          <el-button v-if="isAdmin" size="small" type="primary" @click="openCreate(true)">新建全局供应商</el-button>
        </div>
      </div>
    </template>

    <div class="preference-card">
      <div class="preference-title">我的默认模型</div>
      <div class="preference-row">
        <el-select v-model="preferenceForm.providerId" size="small" clearable placeholder="使用管理员全局默认"
                   style="width: 260px; max-width: 100%;" @change="onPreferenceProviderChange">
          <el-option v-for="p in preferenceProviders" :key="p.providerId"
                     :label="`${p.name}${p.scope === 'GLOBAL' ? '（全局）' : '（个人）'}`"
                     :value="p.providerId" />
        </el-select>
        <el-select v-model="preferenceForm.model" size="small" clearable placeholder="选择模型" style="width: 220px; max-width: 100%;">
          <el-option v-for="model in preferenceModels" :key="model" :label="model" :value="model" />
        </el-select>
        <el-button size="small" type="primary" plain @click="savePreference">保存默认</el-button>
        <span class="hint">当前生效：{{ preference?.resolvedProviderName || '未配置' }} / {{ preference?.resolvedModel || '—' }}</span>
      </div>
    </div>

    <el-table :data="providers" table-layout="fixed" class="ai-table" empty-text="暂无 AI 供应商">
      <el-table-column label="名称" min-width="140">
        <template #default="{ row }">
          <div class="name" :title="row.name">{{ row.name }}</div>
          <div class="hint" :title="row.scope === 'GLOBAL' ? '全局' : '个人'">{{ row.scope === 'GLOBAL' ? '全局' : '个人' }}<span v-if="row.globalDefault"> · 全局默认</span></div>
        </template>
      </el-table-column>
      <el-table-column label="协议" width="136" show-overflow-tooltip>
        <template #default="{ row }">{{ adapterLabel(row.adapterType) }}</template>
      </el-table-column>
      <el-table-column prop="baseUrl" label="Base URL" min-width="190" show-overflow-tooltip />
      <el-table-column label="API Key" width="144" show-overflow-tooltip>
        <template #default="{ row }"><span class="mono">{{ row.apiKeyMask || '—' }}</span></template>
      </el-table-column>
      <el-table-column label="默认模型" min-width="140" show-overflow-tooltip>
        <template #default="{ row }">{{ row.defaultModel || '—' }}</template>
      </el-table-column>
      <el-table-column label="状态" width="84">
        <template #default="{ row }"><el-tag size="small" :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag></template>
      </el-table-column>
      <el-table-column label="操作" width="176">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button link type="primary" size="small" :loading="testingId === row.providerId" @click="test(row)">测试</el-button>
            <el-button link type="primary" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" @click="remove(row)">删除</el-button>
          </div>
        </template>
      </el-table-column>
    </el-table>
  </el-card>

  <el-dialog v-model="visible" :title="form.providerId ? '编辑 AI 供应商' : (form.global ? '新建全局供应商' : '新建个人供应商')" width="min(680px, 94vw)">
    <el-form label-width="110px">
      <el-form-item label="名称" required><el-input v-model="form.name" placeholder="例如：DeepSeek 官方 / OpenCode 中转" /></el-form-item>
      <el-form-item label="协议" required>
        <el-select v-model="form.adapterType" style="width: 100%;">
          <el-option v-for="item in ADAPTERS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="Base URL" required><el-input v-model="form.baseUrl" placeholder="https://api.deepseek.com/v1" /></el-form-item>
      <el-form-item label="API Key" :required="!form.providerId">
        <el-input v-model="form.apiKey" type="password" show-password :placeholder="form.providerId ? '留空表示不修改' : '填写 API Key'" />
      </el-form-item>
      <el-form-item label="模型列表"><el-input v-model="form.modelsText" type="textarea" :rows="3" placeholder="每行一个模型，例如：deepseek-flash" /></el-form-item>
      <el-form-item label="默认模型" required><el-input v-model="form.defaultModel" placeholder="例如：deepseek-flash" /></el-form-item>
      <el-form-item label="扩展配置"><el-input v-model="form.extraConfigJson" type="textarea" :rows="3" placeholder='可选 JSON，例如：{"thinking":true,"reasoningEffort":"high"}' /></el-form-item>
      <el-form-item label="启用"><el-switch v-model="form.enabled" /></el-form-item>
      <el-form-item v-if="isAdmin" label="全局配置">
        <el-checkbox v-model="form.global" :disabled="!!form.providerId">全局共享供应商</el-checkbox>
        <el-checkbox v-model="form.globalDefault" :disabled="!form.global">设为全局默认</el-checkbox>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button :disabled="saving" @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">保存</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.title { font-family: var(--font-display); font-weight: 600; font-size: 17px; }
.subtitle { margin-top: 4px; color: var(--muted); font-size: 12.5px; line-height: 1.6; }
.actions { display: flex; gap: 8px; flex-wrap: wrap; }
.preference-card { border: 1px solid var(--line); background: #faf8f3; border-radius: 10px; padding: 12px 14px; margin-bottom: 14px; }
.preference-title { font-weight: 600; margin-bottom: 8px; }
.preference-row { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
.hint { color: var(--faint); font-size: 12px; }
.name { font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mono { font-family: ui-monospace, SFMono-Regular, Consolas, monospace; font-size: 12px; display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ai-table { width: 100%; }
.ai-table :deep(.el-table__cell) { vertical-align: top; }
.row-actions { display: flex; align-items: center; flex-wrap: nowrap; gap: 2px; white-space: nowrap; }
.row-actions :deep(.el-button + .el-button) { margin-left: 0; }
@media (max-width: 900px) {
  .preference-row > :deep(.el-select) { width: 100% !important; max-width: 100%; }
}
</style>
