<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/store/auth'
import { authApi } from '@/api'
import { SYSTEMS } from '@/utils/dict'
import { canAccessPath } from '@/utils/nav'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const loading = ref(true)
const data = ref({ name: '', options: [], currentSystem: null, currentIdentity: null })

const grouped = computed(() => {
  const map = {}
  for (const opt of data.value.options) {
    if (!map[opt.system]) map[opt.system] = []
    map[opt.system].push(opt)
  }
  return Object.keys(SYSTEMS).filter((s) => map[s]).map((s) => ({ system: s, name: SYSTEMS[s], list: map[s] }))
})

async function enter(system, identity) {
  const session = await auth.select(system, identity)
  const currentIdentity = session?.identity || identity
  const rawRedirect = typeof route.query.redirect === 'string'
    && route.query.redirect.startsWith('/')
    && !route.query.redirect.startsWith('//')
    ? route.query.redirect
    : ''
  const redirect = rawRedirect && canAccessPath(currentIdentity, rawRedirect) ? rawRedirect : '/'
  router.push(redirect)
}

onMounted(async () => {
  if (sessionStorage.getItem('seii.sessionChanged')) {
    sessionStorage.removeItem('seii.sessionChanged')
    ElMessage.warning('身份已在其他标签页变更，请重新选择工作区')
  }
  try {
    data.value = await authApi.options()
  } catch (e) {
    // 未登录等
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="select-page">
    <div class="wrap reveal">
      <header class="head">
        <div class="brand">
          <div class="mark">法</div>
          <div>
            <div class="hello">{{ data.name }}，请选择工作区</div>
            <div class="sub">不同身份对应不同的工作台、待办与权限</div>
          </div>
        </div>
        <el-button text @click="auth.logout().then(() => router.push('/login'))">退出登录</el-button>
      </header>

      <div v-loading="loading">
        <section v-for="(g, gi) in grouped" :key="g.system" class="sys-block">
          <div class="sys-title"><span class="sys-index">0{{ gi + 1 }}</span>{{ g.name }}</div>
          <div class="cards">
            <article
              v-for="(opt, oi) in g.list"
              :key="opt.identity"
              class="card"
              :class="{ active: data.currentSystem === opt.system && data.currentIdentity === opt.identity }"
              :style="{ '--i': oi }"
            >
              <div class="card-top">
                <span class="card-title">{{ opt.identityName }}</span>
                <span class="card-arrow">→</span>
              </div>
              <div class="card-desc">{{ opt.description }}</div>
              <el-button type="primary" plain size="small" @click="enter(opt.system, opt.identity)">进入工作台</el-button>
            </article>
          </div>
        </section>
      </div>
    </div>
  </div>
</template>

<style scoped>
.select-page {
  min-height: 100%;
  background:
    radial-gradient(760px 420px at 88% -10%, rgba(138, 90, 59, .10), transparent 62%),
    var(--paper);
  padding: 44px 28px 60px;
}
.wrap { max-width: 980px; margin: 0 auto; }
.head { display: flex; justify-content: space-between; align-items: flex-start; gap: 16px; margin-bottom: 34px; }
.brand { display: flex; align-items: center; gap: 14px; }
.mark {
  width: 42px; height: 42px; flex: none; display: grid; place-items: center;
  border-radius: 12px; background: var(--ink); color: #f7f4ed;
  font-family: var(--font-display); font-size: 22px;
}
.hello { font-family: var(--font-display); font-size: 26px; font-weight: 600; letter-spacing: .02em; color: var(--ink); }
.sub { margin-top: 5px; font-size: 13px; color: var(--muted); }
.sys-block { margin-bottom: 30px; }
.sys-title { display: flex; align-items: baseline; gap: 10px; font-family: var(--font-display); font-size: 18px; font-weight: 600; letter-spacing: .04em; color: var(--ink-2); margin-bottom: 14px; }
.sys-index { font-size: 11px; letter-spacing: .1em; color: var(--accent); font-family: var(--font-sans); }
.cards { display: flex; flex-wrap: wrap; justify-content: center; gap: 14px; }
.card {
  display: flex; flex-direction: column; gap: 10px;
  flex: 1 1 300px; max-width: 420px;
  background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius-lg);
  padding: 22px; min-height: 150px;
  animation: rise-in var(--dur-slow) var(--ease-out) both;
  animation-delay: calc(var(--i, 0) * 70ms);
  transition: transform var(--dur) var(--ease-out), box-shadow var(--dur) var(--ease-out), border-color var(--dur) ease;
}
.card:hover { transform: translateY(-4px); box-shadow: var(--shadow-md); border-color: var(--line-strong); }
.card.active { border-color: var(--ink); box-shadow: 0 0 0 1px var(--ink); }
.card-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.card-title { font-family: var(--font-display); font-size: 20px; font-weight: 600; letter-spacing: .03em; color: var(--ink); }
.card-arrow { color: var(--faint); transition: transform var(--dur) var(--ease-out), color var(--dur) ease; }
.card:hover .card-arrow { transform: translateX(4px); color: var(--ink); }
.card-desc { flex: 1; color: var(--muted); font-size: 12.5px; line-height: 1.7; }
.card :deep(.el-button) { align-self: flex-start; margin-top: 2px; }

@media (max-width: 640px) {
  .select-page { padding: 28px 18px 44px; }
  .head { flex-direction: column; }
  .hello { font-size: 22px; }
  .cards { flex-direction: column; align-items: stretch; }
  .card { flex: none; width: 100%; max-width: none; box-sizing: border-box; }
}
</style>
