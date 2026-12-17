<script setup>
import { computed, ref } from 'vue'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import {
  compareAnnotationAnswers
} from '@/utils/annotationAnswer'
import {
  DEFAULT_NON_PROP_TYPES,
  DEFAULT_PROP_TYPES,
  DEFAULT_RELATION_TYPES,
  normalizeGuideContent
} from '@/utils/guide'

const props = defineProps({
  questionType: { type: String, default: '' },
  sourceText: { type: String, default: '' },
  documentTitle: { type: String, default: '' },
  studentAnswer: { type: [String, Object, Array], default: '' },
  standardAnswer: { type: [String, Object, Array], default: '' },
  differences: { type: Array, default: () => [] },
  guideContent: { type: Object, default: null }
})

const showDiagrams = ref(true)

const normalizedGuide = computed(() => normalizeGuideContent(props.guideContent))
const nonPropCodeSet = computed(
  () => new Set((normalizedGuide.value.nonProps || DEFAULT_NON_PROP_TYPES).map((item) => item.code))
)
const typeNames = computed(() => {
  const entries = [
    ...(normalizedGuide.value.nonProps || DEFAULT_NON_PROP_TYPES),
    ...(normalizedGuide.value.props || DEFAULT_PROP_TYPES)
  ]
  return Object.fromEntries(entries.map((item) => [item.code, item.name || item.code]))
})
const relationNames = computed(() => {
  const entries = normalizedGuide.value.relations || DEFAULT_RELATION_TYPES
  return Object.fromEntries(entries.map((item) => [String(item.code || '').toUpperCase(), item.name || item.code]))
})

const comparison = computed(() => compareAnnotationAnswers({
  sourceText: props.sourceText,
  studentAnswer: props.studentAnswer,
  standardAnswer: props.standardAnswer,
  questionType: props.questionType,
  nonPropCodes: nonPropCodeSet.value
}))

const hasAnyDiff = computed(() => comparison.value.hasStandard
  && (comparison.value.summary.hasAnyDiff || (props.differences || []).length > 0))

function typeLabel(code) {
  if (!code) return '未标注要素'
  const name = typeNames.value[code]
  return name && name !== code ? `${code} · ${name}` : code
}

function relationTypeLabel(code) {
  const upper = String(code || '').toUpperCase()
  const name = relationNames.value[upper]
  return name ? `${upper} · ${name}` : (upper || '关系')
}

function segStatusInfo(seg, isStandardSide = false) {
  if (!comparison.value.hasStandard) return { text: '已作答', cls: 'st-neutral' }
  if (seg.elementStatus === 'match') return { text: '一致', cls: 'st-match' }
  if (seg.elementStatus === 'mismatch') {
    const peerLabel = typeLabel(seg.counterpartType)
    return {
      text: isStandardSide ? `作答标为 ${seg.counterpartType || '未标注'}` : `应为 ${peerLabel}`,
      cls: 'st-diff'
    }
  }
  return {
    text: isStandardSide ? '标准切片不同' : '切分边界不同',
    cls: isStandardSide ? 'st-missing' : 'st-diff'
  }
}

function cutStatusBadge(seg) {
  if (!comparison.value.hasStandard) return { text: '已切分', cls: 'st-neutral' }
  return seg.cutStatus === 'match'
    ? { text: '切片一致', cls: 'st-match' }
    : { text: '边界不同', cls: 'st-diff' }
}

function relationStatusInfo(rel, isStandardSide = false) {
  if (!comparison.value.hasStandard) return { text: '已标注', cls: 'st-neutral' }
  if (rel.status === 'match') return { text: '一致', cls: 'st-match' }
  if (isStandardSide) return { text: '作答遗漏', cls: 'st-missing' }
  return { text: '标准中无此项', cls: 'st-diff' }
}

function diagramSegmentsFor(sideModel) {
  return (sideModel?.segments || []).map((seg) => ({
    id: seg.propLabel || `S${seg.index}`,
    text: seg.text || '',
    type: seg.elementType || '',
    proposition: seg.isProp !== false
  }))
}

const dimensionChips = computed(() => {
  const { dimensions, summary, hasStandard } = comparison.value
  const list = []
  if (dimensions.cut) {
    list.push({
      key: 'cut',
      label: '切分',
      status: summary.cut.status,
      text: !hasStandard ? '已提交' : (summary.cut.status === 'match' ? '一致' : '有差异')
    })
  }
  if (dimensions.element) {
    list.push({
      key: 'element',
      label: '要素',
      status: summary.element.status,
      text: !hasStandard ? '已提交' : (summary.element.status === 'match' ? '一致' : '有差异')
    })
  }
  if (dimensions.relation) {
    list.push({
      key: 'relation',
      label: '关系',
      status: summary.relation.status,
      text: !hasStandard ? '已提交' : (summary.relation.status === 'match' ? '一致' : '有差异')
    })
  }
  if (dimensions.diagram) {
    list.push({
      key: 'diagram',
      label: '图示',
      status: summary.diagram.status,
      text: !hasStandard ? '已提交' : (summary.diagram.status === 'match' ? '一致' : '有差异')
    })
  }
  return list
})
</script>

<template>
  <div class="diff-viewer">
    <!-- 顶部总览栏：醒目标出“是否有差异”及各维度状态 -->
    <div class="diff-overview" :class="comparison.hasStandard ? (hasAnyDiff ? 'is-diff' : 'is-match') : 'is-pending'">
      <div class="overview-left">
        <span class="overview-badge">
          <template v-if="!comparison.hasStandard">标准答案未发布</template>
          <template v-else-if="hasAnyDiff">存在作答差异</template>
          <template v-else>标注与标准一致</template>
        </span>
        <span v-if="documentTitle" class="overview-doc">关联文书：{{ documentTitle }}</span>
      </div>
      <div class="overview-chips">
        <span
          v-for="chip in dimensionChips"
          :key="chip.key"
          class="dim-chip"
          :class="'dim-' + chip.status"
        >
          {{ chip.label }}：{{ chip.text }}
        </span>
      </div>
    </div>

    <el-alert
      v-if="!comparison.hasSource"
      type="warning"
      :closable="false"
      show-icon
      class="mb-sm"
      title="当前记录未附带文书原文，切分位置暂按字符下标展示。"
    />

    <!-- ① 切分对照：将切分点下标还原成原文句子 -->
    <div v-if="comparison.dimensions.cut" class="dim-card">
      <div class="dim-head">
        <span class="dim-title">① 切分对照（原文还原）</span>
        <div v-if="comparison.hasStandard" class="cut-point-strip">
          <span v-for="n in comparison.summary.cut.matchedCuts" :key="'cm-' + n" class="cut-pill cut-match">✓ 切分 {{ n }}</span>
          <span v-for="n in comparison.summary.cut.studentOnlyCuts" :key="'cs-' + n" class="cut-pill cut-extra">+ 多切 {{ n }}</span>
          <span v-for="n in comparison.summary.cut.standardOnlyCuts" :key="'ct-' + n" class="cut-pill cut-missing">− 漏切 {{ n }}</span>
          <span
            v-if="!comparison.summary.cut.matchedCuts.length && !comparison.summary.cut.studentOnlyCuts.length && !comparison.summary.cut.standardOnlyCuts.length"
            class="cut-empty-note"
          >
            双方均未切分（整段作为 1 段）
          </span>
        </div>
        <div v-else class="cut-point-strip">
          <span v-for="n in comparison.student.cutIndexes" :key="'co-' + n" class="cut-pill cut-neutral">切分 {{ n }}</span>
          <span v-if="!comparison.student.cutIndexes.length" class="cut-empty-note">未设置切分点</span>
        </div>
      </div>

      <div
        v-if="comparison.student.outOfRangeCuts.length || comparison.standard?.outOfRangeCuts?.length"
        class="oob-warn"
      >
        <span v-if="comparison.student.outOfRangeCuts.length">
          作答包含超出原文长度（{{ sourceText.length }} 字）的切分点：{{ comparison.student.outOfRangeCuts.join('、') }}
        </span>
        <span v-if="comparison.standard?.outOfRangeCuts?.length">
          标准答案包含超出原文长度（{{ sourceText.length }} 字）的切分点：{{ comparison.standard.outOfRangeCuts.join('、') }}
        </span>
      </div>

      <div v-if="comparison.hasSource" class="compare-grid" :class="{ 'single-col': !comparison.hasStandard }">
        <div class="compare-col">
          <div class="col-header">
            <span>我的切分</span>
            <span class="col-count">共 {{ comparison.student.segments.length }} 段</span>
          </div>
          <div class="seg-list">
            <div
              v-for="seg in comparison.student.segments"
              :key="'stu-cut-' + seg.key"
              class="seg-box"
              :class="cutStatusBadge(seg).cls"
            >
              <div class="seg-meta">
                <span class="seg-idx">第 {{ seg.index }} 段</span>
                <span class="seg-range">[{{ seg.start }}, {{ seg.end }}] · {{ seg.text.length }}字</span>
                <span class="seg-status" :class="cutStatusBadge(seg).cls">{{ cutStatusBadge(seg).text }}</span>
              </div>
              <div class="seg-text">{{ seg.text }}</div>
            </div>
          </div>
        </div>

        <div v-if="comparison.hasStandard" class="compare-col">
          <div class="col-header">
            <span>标准切分</span>
            <span class="col-count">共 {{ comparison.standard.segments.length }} 段</span>
          </div>
          <div class="seg-list">
            <div
              v-for="seg in comparison.standard.segments"
              :key="'std-cut-' + seg.key"
              class="seg-box"
              :class="seg.cutStatus === 'match' ? 'st-match' : 'st-missing'"
            >
              <div class="seg-meta">
                <span class="seg-idx">第 {{ seg.index }} 段</span>
                <span class="seg-range">[{{ seg.start }}, {{ seg.end }}] · {{ seg.text.length }}字</span>
                <span class="seg-status" :class="seg.cutStatus === 'match' ? 'st-match' : 'st-missing'">
                  {{ seg.cutStatus === 'match' ? '切片一致' : '标准切分片段' }}
                </span>
              </div>
              <div class="seg-text">{{ seg.text }}</div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- ② 要素对照 -->
    <div v-if="comparison.dimensions.element" class="dim-card">
      <div class="dim-head">
        <span class="dim-title">② 要素标注对照</span>
        <span v-if="comparison.hasStandard && comparison.summary.element.status === 'diff'" class="dim-hint diff-text">
          存在要素标注或切分边界差异，请核对下方红/蓝高亮片段
        </span>
        <span v-else-if="comparison.hasStandard" class="dim-hint match-text">各段要素标注与标准答案一致</span>
      </div>

      <div v-if="comparison.hasSource" class="compare-grid" :class="{ 'single-col': !comparison.hasStandard }">
        <div class="compare-col">
          <div class="col-header">
            <span>我的要素标注</span>
            <span class="col-count">{{ comparison.student.segments.filter((s) => s.elementType).length }} / {{ comparison.student.segments.length }} 已标</span>
          </div>
          <div class="seg-list">
            <div
              v-for="seg in comparison.student.segments"
              :key="'stu-el-' + seg.key"
              class="seg-box"
              :class="segStatusInfo(seg, false).cls"
            >
              <div class="seg-meta">
                <span class="prop-badge" :class="{ 'non-prop': !seg.isProp }">{{ seg.propLabel || `第${seg.index}段` }}</span>
                <span class="el-tag" :class="{ empty: !seg.elementType }">{{ typeLabel(seg.elementType) }}</span>
                <span class="seg-status" :class="segStatusInfo(seg, false).cls">{{ segStatusInfo(seg, false).text }}</span>
              </div>
              <div class="seg-text">{{ seg.text }}</div>
            </div>
          </div>
        </div>

        <div v-if="comparison.hasStandard" class="compare-col">
          <div class="col-header">
            <span>标准要素标注</span>
            <span class="col-count">{{ comparison.standard.segments.filter((s) => s.elementType).length }} / {{ comparison.standard.segments.length }} 已标</span>
          </div>
          <div class="seg-list">
            <div
              v-for="seg in comparison.standard.segments"
              :key="'std-el-' + seg.key"
              class="seg-box"
              :class="segStatusInfo(seg, true).cls"
            >
              <div class="seg-meta">
                <span class="prop-badge" :class="{ 'non-prop': !seg.isProp }">{{ seg.propLabel || `第${seg.index}段` }}</span>
                <span class="el-tag" :class="{ empty: !seg.elementType }">{{ typeLabel(seg.elementType) }}</span>
                <span class="seg-status" :class="segStatusInfo(seg, true).cls">{{ segStatusInfo(seg, true).text }}</span>
              </div>
              <div class="seg-text">{{ seg.text }}</div>
            </div>
          </div>
        </div>
      </div>

      <div v-else class="compare-grid" :class="{ 'single-col': !comparison.hasStandard }">
        <div class="compare-col">
          <div class="col-header"><span>我的要素标注</span></div>
          <div class="token-pills">
            <span v-for="t in comparison.student.rawElementTokens" :key="'st-' + t.key" class="token-chip">
              <b>{{ t.key }}</b>：{{ typeLabel(t.type) }}
            </span>
            <span v-if="!comparison.student.rawElementTokens.length" class="empty-note">未填写要素</span>
          </div>
        </div>
        <div v-if="comparison.hasStandard" class="compare-col">
          <div class="col-header"><span>标准要素标注</span></div>
          <div class="token-pills">
            <span v-for="t in comparison.standard.rawElementTokens" :key="'sd-' + t.key" class="token-chip">
              <b>{{ t.key }}</b>：{{ typeLabel(t.type) }}
            </span>
            <span v-if="!comparison.standard.rawElementTokens.length" class="empty-note">无标准要素</span>
          </div>
        </div>
      </div>
    </div>

    <!-- ③ 关系标注对照（附命题原文展开） -->
    <div v-if="comparison.dimensions.relation" class="dim-card">
      <div class="dim-head">
        <span class="dim-title">③ 关系标注对照</span>
        <span v-if="comparison.hasStandard && comparison.summary.relation.status === 'diff'" class="dim-hint diff-text">
          存在多余或遗漏的关系表达式
        </span>
        <span v-else-if="comparison.hasStandard" class="dim-hint match-text">
          关系表达式一致{{ comparison.summary.cut.status === 'diff' ? '（注意：双方切分边界不同，请核对各自命题原文）' : '' }}
        </span>
      </div>

      <div class="compare-grid" :class="{ 'single-col': !comparison.hasStandard }">
        <div class="compare-col">
          <div class="col-header">
            <span>我的关系</span>
            <span class="col-count">{{ comparison.student.relations.length }} 条</span>
          </div>
          <div v-if="comparison.student.relations.length" class="rel-list">
            <div
              v-for="(rel, idx) in comparison.student.relations"
              :key="'stu-rel-' + idx"
              class="rel-card"
              :class="relationStatusInfo(rel, false).cls"
            >
              <div class="rel-top">
                <span class="rel-type-pill">{{ relationTypeLabel(rel.type) }}</span>
                <code class="rel-formula">{{ rel.canonical || rel.formal }}</code>
                <span class="seg-status" :class="relationStatusInfo(rel, false).cls">{{ relationStatusInfo(rel, false).text }}</span>
              </div>
              <div v-if="rel.memberSnippets.some((m) => m.text)" class="rel-members">
                <div v-for="m in rel.memberSnippets" :key="m.id" class="rel-member-row">
                  <span class="member-id">{{ m.id }}</span>
                  <span class="member-text">{{ m.text || '（对应切片未找到）' }}</span>
                </div>
              </div>
            </div>
          </div>
          <div v-else class="empty-note">未标注关系</div>
        </div>

        <div v-if="comparison.hasStandard" class="compare-col">
          <div class="col-header">
            <span>标准关系</span>
            <span class="col-count">{{ comparison.standard.relations.length }} 条</span>
          </div>
          <div v-if="comparison.standard.relations.length" class="rel-list">
            <div
              v-for="(rel, idx) in comparison.standard.relations"
              :key="'std-rel-' + idx"
              class="rel-card"
              :class="relationStatusInfo(rel, true).cls"
            >
              <div class="rel-top">
                <span class="rel-type-pill">{{ relationTypeLabel(rel.type) }}</span>
                <code class="rel-formula">{{ rel.canonical || rel.formal }}</code>
                <span class="seg-status" :class="relationStatusInfo(rel, true).cls">{{ relationStatusInfo(rel, true).text }}</span>
              </div>
              <div v-if="rel.memberSnippets.some((m) => m.text)" class="rel-members">
                <div v-for="m in rel.memberSnippets" :key="m.id" class="rel-member-row">
                  <span class="member-id">{{ m.id }}</span>
                  <span class="member-text">{{ m.text || '（对应切片未找到）' }}</span>
                </div>
              </div>
            </div>
          </div>
          <div v-else class="empty-note">标准答案未配置关系</div>
        </div>
      </div>
    </div>

    <!-- ④ 论证图示对照 -->
    <div v-if="comparison.dimensions.diagram" class="dim-card">
      <div class="dim-head">
        <span class="dim-title">④ 论证图示对照</span>
        <button
          v-if="comparison.student.diagrams.length || comparison.standard?.diagrams?.length"
          type="button"
          class="toggle-diagram-btn"
          @click="showDiagrams = !showDiagrams"
        >
          {{ showDiagrams ? '收起 SVG 图示对比' : '展开 SVG 图示对比' }}
        </button>
      </div>

      <div
        v-if="comparison.student.diagramExprs.length || comparison.standard?.diagramExprs?.length"
        class="compare-grid mb-sm"
        :class="{ 'single-col': !comparison.hasStandard }"
      >
        <div class="compare-col">
          <div class="col-header"><span>我的图示关系式</span></div>
          <div class="token-pills">
            <span
              v-for="(item, idx) in comparison.student.diagramExprs"
              :key="'sdia-' + idx"
              class="token-chip"
              :class="!comparison.hasStandard ? 'st-neutral' : (item.status === 'match' ? 'st-match' : 'st-diff')"
            >
              {{ item.canonical || item.formal }}
            </span>
            <span v-if="!comparison.student.diagramExprs.length" class="empty-note">未填写图示</span>
          </div>
        </div>
        <div v-if="comparison.hasStandard" class="compare-col">
          <div class="col-header"><span>标准图示关系式</span></div>
          <div class="token-pills">
            <span
              v-for="(item, idx) in comparison.standard.diagramExprs"
              :key="'tdia-' + idx"
              class="token-chip"
              :class="item.status === 'match' ? 'st-match' : 'st-missing'"
            >
              {{ item.canonical || item.formal }}
            </span>
            <span v-if="!comparison.standard.diagramExprs.length" class="empty-note">无标准图示关系式</span>
          </div>
        </div>
      </div>

      <div
        v-if="showDiagrams && (comparison.student.diagrams.length || comparison.standard?.diagrams?.length)"
        class="compare-grid diagram-compare-grid"
        :class="{ 'single-col': !comparison.hasStandard }"
      >
        <div class="compare-col">
          <div class="col-header"><span>我的论证图示</span></div>
          <ArgumentDiagram
            v-if="comparison.student.diagrams.length"
            :diagrams="comparison.student.diagrams"
            :segments="diagramSegmentsFor(comparison.student)"
            :rules="normalizedGuide.diagramRules"
            readonly
          />
          <div v-else class="empty-note">暂无可预览的作答图示</div>
        </div>
        <div v-if="comparison.hasStandard" class="compare-col">
          <div class="col-header"><span>标准论证图示</span></div>
          <ArgumentDiagram
            v-if="comparison.standard.diagrams.length"
            :diagrams="comparison.standard.diagrams"
            :segments="diagramSegmentsFor(comparison.standard)"
            :rules="normalizedGuide.diagramRules"
            readonly
          />
          <div v-else class="empty-note">暂无可预览的标准图示</div>
        </div>
      </div>
    </div>

    <!-- 后端返回的逐项系统比对表格（仅标准答案发布后展示，保留作兜底参考） -->
    <details v-if="comparison.hasStandard && (differences || []).length" class="backend-diffs-box">
      <summary>查看系统自动比对明细（{{ differences.length }} 项）</summary>
      <el-table :data="differences" size="small" border class="diff-table">
        <el-table-column prop="type" label="类型" width="100" />
        <el-table-column prop="object" label="对象" width="120" />
        <el-table-column prop="standard" label="标准" min-width="140" />
        <el-table-column prop="student" label="学生" min-width="140" />
        <el-table-column prop="note" label="说明" min-width="160" />
      </el-table>
    </details>
  </div>
</template>

<style scoped>
.diff-viewer { display: flex; flex-direction: column; gap: 12px; margin-top: 8px; }
.mb-sm { margin-bottom: 8px; }

.diff-overview {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 12px;
  padding: 10px 14px;
  border-radius: 10px;
  border: 1px solid var(--line, #e6dfd2);
  background: #faf7f0;
}
.diff-overview.is-diff { background: #fff7f3; border-color: #f3c4b2; }
.diff-overview.is-match { background: #f2f9f4; border-color: #b7dfc4; }
.diff-overview.is-pending { background: #f8f6f1; border-color: var(--line, #e6dfd2); }

.overview-left { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.overview-badge {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12.5px;
  font-weight: 700;
}
.is-diff .overview-badge { background: #dc2626; color: #fff; }
.is-match .overview-badge { background: #15803d; color: #fff; }
.is-pending .overview-badge { background: #57534e; color: #fff; }
.overview-doc { font-size: 12.5px; color: var(--muted, #6a6357); }

.overview-chips { display: flex; flex-wrap: wrap; gap: 6px; }
.dim-chip {
  font-size: 12px;
  font-weight: 600;
  padding: 2px 9px;
  border-radius: 999px;
  border: 1px solid transparent;
}
.dim-match { background: #e8f7ee; color: #166534; border-color: #b7dfc4; }
.dim-diff { background: #fee2e2; color: #991b1b; border-color: #fecaca; }
.dim-pending { background: #f1ede4; color: #57534e; border-color: #dfd8ca; }

.dim-card {
  border: 1px solid var(--line, #e6dfd2);
  border-radius: 10px;
  padding: 12px;
  background: #fffdf9;
}
.dim-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}
.dim-title { font-weight: 700; font-size: 14px; color: var(--ink, #1f1d1a); }
.dim-hint { font-size: 12px; font-weight: 500; }
.diff-text { color: #b91c1c; }
.match-text { color: #15803d; }

.cut-point-strip { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.cut-pill {
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 6px;
}
.cut-match { background: #e8f7ee; color: #166534; border: 1px solid #b7dfc4; }
.cut-extra { background: #fee2e2; color: #991b1b; border: 1px solid #fecaca; }
.cut-missing { background: #dbeafe; color: #1e40af; border: 1px solid #bfdbfe; }
.cut-neutral { background: #f3efe6; color: #3f3b34; border: 1px solid #dfd8ca; }
.cut-empty-note { font-size: 12px; color: var(--muted, #6a6357); }

.oob-warn {
  display: flex;
  flex-direction: column;
  gap: 3px;
  margin-bottom: 10px;
  padding: 8px 10px;
  border-radius: 8px;
  background: #fff7ed;
  border: 1px solid #fed7aa;
  color: #9a3412;
  font-size: 12.5px;
}

.compare-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.compare-grid.single-col { grid-template-columns: 1fr; }
.compare-col {
  min-width: 0;
  border: 1px solid #ece5d8;
  border-radius: 8px;
  padding: 10px;
  background: #ffffff;
}
.col-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12.5px;
  font-weight: 700;
  color: #3a342b;
  padding-bottom: 6px;
  margin-bottom: 8px;
  border-bottom: 1px dashed #e6dfd2;
}
.col-count { font-weight: 500; color: var(--faint, #8c8478); }

.seg-list, .rel-list { display: flex; flex-direction: column; gap: 8px; }
.seg-box, .rel-card {
  border-radius: 8px;
  padding: 8px 10px;
  border: 1px solid #e6dfd2;
  border-left-width: 4px;
  background: #fff;
}
.seg-box.st-match, .rel-card.st-match { border-left-color: #16a34a; background: #f8fdf9; }
.seg-box.st-diff, .rel-card.st-diff { border-left-color: #dc2626; background: #fff6f6; border-color: #fecaca; border-left-width: 4px; }
.seg-box.st-missing, .rel-card.st-missing { border-left-color: #2563eb; background: #f4f8ff; border-color: #bfdbfe; border-left-width: 4px; }
.seg-box.st-neutral, .rel-card.st-neutral { border-left-color: #78716c; background: #faf9f6; }

.seg-meta, .rel-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 5px;
}
.seg-idx { font-size: 12px; font-weight: 700; color: #1f1d1a; }
.seg-range { font-size: 11.5px; color: var(--faint, #8c8478); font-family: ui-monospace, monospace; }
.seg-status {
  margin-left: auto;
  font-size: 11.5px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 999px;
}
.seg-status.st-match { background: #dcfce7; color: #166534; }
.seg-status.st-diff { background: #fee2e2; color: #991b1b; }
.seg-status.st-missing { background: #dbeafe; color: #1e40af; }
.seg-status.st-neutral { background: #f1ede4; color: #57534e; }

.seg-text {
  font-size: 13px;
  line-height: 1.65;
  color: #1f1d1a;
  word-break: break-word;
}

.prop-badge {
  font-size: 11.5px;
  font-weight: 700;
  padding: 1px 7px;
  border-radius: 5px;
  background: #1f1d1a;
  color: #fff;
}
.prop-badge.non-prop { background: #6b7280; }

.el-tag {
  font-size: 12px;
  font-weight: 600;
  padding: 1px 8px;
  border-radius: 5px;
  background: #eef2ff;
  color: #1e3a8a;
  border: 1px solid #c7d2fe;
}
.el-tag.empty { background: #f3f4f6; color: #6b7280; border-color: #d1d5db; }

.rel-type-pill {
  font-size: 11.5px;
  font-weight: 700;
  padding: 1px 7px;
  border-radius: 5px;
  background: #f3efe6;
  color: #3a342b;
}
.rel-formula {
  font-size: 13px;
  font-weight: 700;
  color: #1f1d1a;
  background: rgba(0, 0, 0, 0.04);
  padding: 1px 6px;
  border-radius: 4px;
}
.rel-members {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-top: 4px;
  padding-top: 5px;
  border-top: 1px dashed #e6dfd2;
}
.rel-member-row { display: flex; gap: 6px; font-size: 12px; line-height: 1.5; color: #3a342b; }
.member-id { font-weight: 700; color: #1d4ed8; flex: none; }
.member-text { color: #3a342b; word-break: break-word; }

.token-pills { display: flex; flex-wrap: wrap; gap: 6px; }
.token-chip {
  font-size: 12.5px;
  padding: 3px 9px;
  border-radius: 6px;
  border: 1px solid #dfd8ca;
  background: #faf8f3;
  color: #1f1d1a;
}
.token-chip.st-match { background: #e8f7ee; border-color: #b7dfc4; color: #166534; }
.token-chip.st-diff { background: #fee2e2; border-color: #fecaca; color: #991b1b; }
.token-chip.st-missing { background: #dbeafe; border-color: #bfdbfe; color: #1e40af; }

.empty-note { font-size: 12.5px; color: var(--faint, #8c8478); padding: 4px 0; }

.toggle-diagram-btn {
  appearance: none;
  cursor: pointer;
  font-size: 12px;
  font-weight: 600;
  padding: 4px 10px;
  border-radius: 6px;
  border: 1px solid #d6cdbc;
  background: #ffffff;
  color: #1f1d1a;
}
.toggle-diagram-btn:hover { background: #f5f0e6; }

.diagram-compare-grid :deep(.svg-scroll) { max-height: 320px; }
.diagram-compare-grid :deep(.diagram-wrap) { padding: 10px; margin-bottom: 0; }

.backend-diffs-box {
  border: 1px solid var(--line, #e6dfd2);
  border-radius: 8px;
  padding: 8px 12px;
  background: #faf8f3;
}
.backend-diffs-box summary {
  cursor: pointer;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--muted, #6a6357);
  outline: none;
}
.diff-table { margin-top: 8px; }

@media (max-width: 760px) {
  .compare-grid { grid-template-columns: 1fr; }
}
</style>
