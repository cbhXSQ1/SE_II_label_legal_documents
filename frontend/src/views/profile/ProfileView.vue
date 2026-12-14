<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { profileApi } from '@/api'
import { useAuthStore } from '@/store/auth'
import { clearSession } from '@/utils/session'

const router = useRouter()
const auth = useAuthStore()
const loading = ref(false)
const saving = ref(false)
const changing = ref(false)
const profile = ref(null)
const form = reactive({ name: '', unit: '' })
const password = reactive({ oldPassword: '', newPassword: '', confirm: '' })

const avatarText = computed(() => String(profile.value?.name || auth.name || '?').slice(0, 1))
const roleTags = computed(() => (profile.value?.roles || []).map((role) => role.name || role.code))
const currentIdentity = computed(() => {
  if (!profile.value?.identityName) return '尚未选择身份'
  return `${profile.value.systemName || ''} · ${profile.value.identityName}`
})

async function load() {
  loading.value = true
  try {
    const data = await profileApi.get()
    profile.value = data
    form.name = data.name || ''
    form.unit = data.unit || ''
  } finally {
    loading.value = false
  }
}

async function saveProfile() {
  if (saving.value) return
  const name = (form.name || '').trim()
  if (!name) {
    ElMessage.warning('请填写显示名称')
    return
  }
  saving.value = true
  try {
    const data = await profileApi.update({ name, unit: (form.unit || '').trim() })
    profile.value = data
    auth.updateLocalProfile(data.name, data.unit)
    ElMessage.success('个人资料已保存')
  } finally {
    saving.value = false
  }
}

async function changePassword() {
  if (changing.value) return
  if (!password.oldPassword) {
    ElMessage.warning('请填写原密码')
    return
  }
  if (!password.newPassword || password.newPassword.length < 8) {
    ElMessage.warning('新密码至少 8 位')
    return
  }
  if (password.newPassword !== password.confirm) {
    ElMessage.warning('两次输入的新密码不一致')
    return
  }
  changing.value = true
  try {
    await profileApi.changePassword({
      oldPassword: password.oldPassword,
      newPassword: password.newPassword
    })
    password.oldPassword = ''
    password.newPassword = ''
    password.confirm = ''
    await ElMessageBox.alert('请重新登录', '密码已修改', {
      confirmButtonText: '重新登录',
      showClose: false,
      closeOnClickModal: false
    })
    clearSession()
    auth.$reset()
    router.replace('/login')
  } finally {
    changing.value = false
  }
}

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="profile-page">
    <section class="profile-card">
      <div class="profile-head">
        <div class="avatar-lg">{{ avatarText }}</div>
        <div class="head-text">
          <h2>{{ profile?.name || auth.name }}</h2>
          <p class="muted">{{ profile?.account || '—' }} · {{ profile?.unit || '未填写单位' }}</p>
          <p class="muted">当前身份：{{ currentIdentity }}</p>
          <div class="role-tags">
            <el-tag v-for="role in roleTags" :key="role" size="small" effect="plain">{{ role }}</el-tag>
            <el-tag v-if="!roleTags.length" size="small" type="info">无角色</el-tag>
          </div>
        </div>
      </div>

      <el-divider content-position="left">基本资料</el-divider>
      <el-form label-width="96px" class="profile-form">
        <el-form-item label="登录账号">
          <el-input :model-value="profile?.account || ''" disabled />
        </el-form-item>
        <el-form-item label="显示名称">
          <el-input v-model="form.name" maxlength="50" show-word-limit />
        </el-form-item>
        <el-form-item label="单位">
          <el-input v-model="form.unit" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="saveProfile">保存资料</el-button>
        </el-form-item>
      </el-form>
    </section>

    <section class="profile-card">
      <el-divider content-position="left">修改密码</el-divider>
      <p class="muted hint">修改成功后所有设备都会退出，需要重新登录。新密码 8-64 位，需同时包含字母和数字。</p>
      <el-form label-width="96px" class="profile-form">
        <el-form-item label="原密码">
          <el-input v-model="password.oldPassword" type="password" show-password autocomplete="current-password" />
        </el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="password.newPassword" type="password" show-password autocomplete="new-password" />
        </el-form-item>
        <el-form-item label="确认新密码">
          <el-input v-model="password.confirm" type="password" show-password autocomplete="new-password" />
        </el-form-item>
        <el-form-item>
          <el-button type="danger" :loading="changing" @click="changePassword">修改密码</el-button>
        </el-form-item>
      </el-form>
    </section>
  </div>
</template>

<style scoped>
.profile-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
  max-width: 760px;
}
.profile-card {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  padding: 20px 22px;
}
.profile-head {
  display: flex;
  gap: 18px;
  align-items: center;
}
.avatar-lg {
  width: 64px;
  height: 64px;
  border-radius: 18px;
  display: grid;
  place-items: center;
  background: var(--el-color-primary-light-8);
  color: var(--el-color-primary);
  font-size: 26px;
  font-weight: 700;
}
.head-text h2 {
  margin: 0 0 6px;
  font-size: 20px;
}
.head-text p {
  margin: 2px 0;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.role-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}
.profile-form {
  max-width: 480px;
  margin-top: 8px;
}
.hint {
  margin: 0 0 8px;
}
</style>
