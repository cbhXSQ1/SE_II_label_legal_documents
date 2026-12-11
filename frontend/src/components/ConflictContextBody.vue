<script setup>
import { computed } from 'vue'

const props = defineProps({
  documentText: { type: String, default: '' },
  segmentsA: { type: Array, default: () => [] },
  segmentsB: { type: Array, default: () => [] },
  nameA: { type: String, default: '标注员一' },
  nameB: { type: String, default: '标注员二' },
  highlightA: { type: Array, default: () => [] },
  highlightB: { type: Array, default: () => [] },
  row: { type: Object, default: null }
})

const hitsA = computed(() => new Set(props.highlightA || []))
const hitsB = computed(() => new Set(props.highlightB || []))
</script>

<template>
  <div>
    <div v-if="row" class="conflict-head">
      当前冲突：{{ row.differenceType || row.type || '差异' }} / {{ row.differenceObject || row.object || '-' }}
    </div>
    <div class="section-title">裁判理由原文</div>
    <div class="original-text">{{ documentText || '暂无可展示的原文' }}</div>

    <div class="seg-columns">
      <div class="seg-panel">
        <div class="section-title">{{ nameA }} 的标注 / 切分</div>
        <div class="seg-list">
          <div v-for="seg in segmentsA" :key="seg.id" class="seg-item" :class="{ hit: hitsA.has(seg.id) }">
            <div class="seg-line">
              <span class="seg-id">{{ seg.id }}</span>
              <el-tag v-if="seg.type" size="small" type="primary">{{ seg.type }}</el-tag>
              <span class="seg-range" v-if="seg.start != null && seg.end != null">{{ seg.start }}-{{ seg.end }}</span>
            </div>
            <div class="seg-text">{{ seg.text || '（空段落）' }}</div>
          </div>
          <div v-if="!segmentsA.length" class="empty">该标注员没有切分记录</div>
        </div>
      </div>

      <div class="seg-panel">
        <div class="section-title">{{ nameB }} 的标注 / 切分</div>
        <div class="seg-list">
          <div v-for="seg in segmentsB" :key="seg.id" class="seg-item" :class="{ hit: hitsB.has(seg.id) }">
            <div class="seg-line">
              <span class="seg-id">{{ seg.id }}</span>
              <el-tag v-if="seg.type" size="small" type="success">{{ seg.type }}</el-tag>
              <span class="seg-range" v-if="seg.start != null && seg.end != null">{{ seg.start }}-{{ seg.end }}</span>
            </div>
            <div class="seg-text">{{ seg.text || '（空段落）' }}</div>
          </div>
          <div v-if="!segmentsB.length" class="empty">该标注员没有切分记录</div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.conflict-head { color: var(--muted); font-size: 13px; margin-bottom: 10px; }
.section-title { font-weight: 600; margin: 8px 0; }
.original-text {
  max-height: 180px;
  overflow: auto;
  background: #f7f4ee;
  border: 1px solid #ebeef5;
  border-radius: 6px;
  padding: 10px 12px;
  line-height: 1.8;
  font-size: 13px;
  color: var(--ink-2);
  white-space: pre-wrap;
}
.seg-columns { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; margin-top: 8px; }
.seg-panel { min-width: 0; }
.seg-list { max-height: 360px; overflow: auto; border: 1px solid #ebeef5; border-radius: 6px; }
.seg-item { padding: 8px 10px; border-bottom: 1px solid #f0f0f0; font-size: 13px; }
.seg-item:last-child { border-bottom: none; }
.seg-item.hit { background: #fdf6ec; border-left: 3px solid #e6a23c; }
.seg-line { display: flex; align-items: center; gap: 4px 8px; flex-wrap: wrap; }
.seg-id { color: var(--ink); font-weight: 700; min-width: 28px; }
.seg-range { color: #b6afa4; font-size: 12px; }
.seg-text { color: var(--ink-2); line-height: 1.7; margin-top: 3px; word-break: break-all; }
.empty { color: var(--faint); padding: 12px; }
@media (max-width: 760px) { .seg-columns { grid-template-columns: 1fr; } }
</style>
