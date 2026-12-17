<script setup>
import { ref, computed, watch, nextTick } from 'vue'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import { DEFAULT_NON_PROP_TYPES, DEFAULT_RELATION_TYPES } from '@/utils/guide'
import {
  buildMappedRelationRows,
  buildSegElementComparisonRows,
  compareAnnotationAnswers
} from '@/utils/annotationAnswer'

const props = defineProps({
  questionType: { type: String, default: '' },
  sourceText: { type: String, default: '' },
  fullDocumentText: { type: String, default: '' },
  documentTitle: { type: String, default: '' },
  studentAnswer: { type: [String, Object, Array], default: '' },
  standardAnswer: { type: [String, Object, Array], default: null },
  differences: { type: Array, default: () => [] },
  guideContent: { type: Object, default: null },
  aiReviewAllowed: { type: Boolean, default: false },
  aiReviewBlockedText: { type: String, default: '提交作答后才能使用 AI 点评' },
  activeTab: { type: String, default: 'segEl' }
})

const emit = defineEmits(['update:activeTab', 'ask-ai', 'summary'])

const paperRef = ref(null)
const docCollapsed = ref(false)
const onlyDiff = ref(false)
const diagramLayoutMode = ref('mine')
const activeStuSegs = ref([])
const activeStdSegs = ref([])
const activeRelIdx = ref(null)
const activeSelectionKey = ref(null)
const expandedStdRefs = ref({})

const nonPropCodeSet = computed(() => {
  const list = props.guideContent?.nonProps?.length ? props.guideContent.nonProps : DEFAULT_NON_PROP_TYPES
  return new Set(list.map((item) => String(item.code || '').trim()).filter(Boolean))
})

const relationNameMap = computed(() => {
  const list = props.guideContent?.relations?.length ? props.guideContent.relations : DEFAULT_RELATION_TYPES
  return Object.fromEntries(list.map((item) => [String(item.code || '').toUpperCase(), item.name || item.code]))
})

const multiRelationCodes = computed(() => {
  const list = props.guideContent?.relations?.length ? props.guideContent.relations : DEFAULT_RELATION_TYPES
  return list.filter((item) => item.arrow === false || item.code === 'J' || item.code === 'I').map((item) => item.code)
})

const comparison = computed(() => compareAnnotationAnswers({
  sourceText: props.sourceText || '',
  studentAnswer: props.studentAnswer ?? '',
  standardAnswer: props.standardAnswer ?? '',
  questionType: props.questionType || '',
  nonPropCodes: nonPropCodeSet.value
}))

const hasStandard = computed(() => comparison.value.hasStandard)
const hasSource = computed(() => comparison.value.hasSource)
const dimensions = computed(() => comparison.value.dimensions)
const studentModel = computed(() => comparison.value.student)
const standardModel = computed(() => comparison.value.standard)

const segElRows = computed(() => buildSegElementComparisonRows({
  studentSegments: studentModel.value.segments,
  standardSegments: standardModel.value?.segments || [],
  hasStandard: hasStandard.value
}))

const filteredSegElRows = computed(() => {
  if (!hasStandard.value || !onlyDiff.value) return segElRows.value
  return segElRows.value.filter((r) => r.cutStatus !== 'ok' || r.elStatus !== 'ok')
})

// 为每条展示的“重复标准段落”预先计算是否为首次出现，保持与 Demo 一致的折叠体验
const segElDecoratedRows = computed(() => {
  const seenStdIds = new Set()
  return filteredSegElRows.value.map((r) => {
    const overlaps = (r.overlaps || []).map((s) => {
      const firstSeen = !seenStdIds.has(s.index)
      if (firstSeen) seenStdIds.add(s.index)
      return { seg: s, isRepeat: !firstSeen, refKey: `${r.idx}:${s.index}` }
    })
    return { ...r, overlaps }
  })
})

const relRows = computed(() => buildMappedRelationRows({
  studentRelations: studentModel.value.relations,
  standardRelations: standardModel.value?.relations || [],
  studentSegments: studentModel.value.segments,
  standardSegments: standardModel.value?.segments || [],
  hasStandard: hasStandard.value,
  multiRelationCodes: multiRelationCodes.value,
  relationNames: relationNameMap.value
}))

const filteredRelRows = computed(() => {
  const indexed = relRows.value.map((r, i) => ({ ...r, _relIdx: i }))
  if (!hasStandard.value || !onlyDiff.value) return indexed
  return indexed.filter((r) => r.status !== 'ok')
})

const cutDiffCount = computed(() => (hasStandard.value ? segElRows.value.filter((r) => r.cutStatus !== 'ok').length : 0))
const elDiffCount = computed(() => (hasStandard.value && dimensions.value.element
  ? segElRows.value.filter((r) => r.elStatus !== 'ok').length
  : 0))
const relDiffCount = computed(() => (hasStandard.value && dimensions.value.relation
  ? relRows.value.filter((r) => r.status !== 'ok').length
  : 0))

const studentDiagrams = computed(() => studentModel.value.diagrams || [])
const standardDiagrams = computed(() => standardModel.value?.diagrams || [])

const hasDiagramDiff = computed(() => {
  if (!hasStandard.value || !dimensions.value.diagram) return false
  if (comparison.value.summary.diagram.status === 'diff') return true
  if (cutDiffCount.value > 0 || elDiffCount.value > 0 || relDiffCount.value > 0) return true
  const stuNodes = studentDiagrams.value[0]?.nodes?.length || 0
  const stdNodes = standardDiagrams.value[0]?.nodes?.length || 0
  return stuNodes !== stdNodes
})

const visibleTabs = computed(() => {
  const tabs = []
  if (hasSource.value || !dimensions.value.relation) {
    const segTotalDiff = cutDiffCount.value + elDiffCount.value
    tabs.push({
      key: 'segEl',
      label: dimensions.value.element ? '切分与要素' : '切分',
      hasDiff: hasStandard.value && segTotalDiff > 0,
      tip: hasStandard.value && segTotalDiff > 0 ? `该部分存在 ${segTotalDiff} 处与标准答案不同的项` : ''
    })
  }
  if (dimensions.value.relation) {
    tabs.push({
      key: 'relation',
      label: '关系',
      hasDiff: hasStandard.value && relDiffCount.value > 0,
      tip: hasStandard.value && relDiffCount.value > 0 ? `该部分存在 ${relDiffCount.value} 处与标准答案不同的关系` : ''
    })
  }
  if (dimensions.value.diagram) {
    tabs.push({
      key: 'diagram',
      label: '论证图示',
      hasDiff: hasStandard.value && hasDiagramDiff.value,
      tip: hasStandard.value && hasDiagramDiff.value ? '该部分论证图示结构与标准答案不同' : ''
    })
  }
  return tabs
})

const currentTab = computed({
  get() {
    const keys = visibleTabs.value.map((t) => t.key)
    if (keys.includes(props.activeTab)) return props.activeTab
    return keys[0] || 'segEl'
  },
  set(val) {
    emit('update:activeTab', val)
  }
})

function switchTab(key) {
  currentTab.value = key
}

watch(
  [hasStandard, cutDiffCount, elDiffCount, relDiffCount, hasDiagramDiff, segElRows, relRows, studentDiagrams],
  () => {
    emit('summary', {
      hasStandard: hasStandard.value,
      hasSource: hasSource.value,
      dimensions: dimensions.value,
      cutDiffCount: cutDiffCount.value,
      elDiffCount: elDiffCount.value,
      relDiffCount: relDiffCount.value,
      hasDiagramDiff: hasDiagramDiff.value,
      segCount: studentModel.value.segments.length,
      relCount: relRows.value.length,
      diagramNodeCount: studentDiagrams.value[0]?.nodes?.length || 0,
      cutStatus: cutDiffCount.value > 0 ? 'diff' : 'ok',
      elStatus: elDiffCount.value > 0 ? 'diff' : 'ok',
      relStatus: relDiffCount.value > 0 ? 'diff' : 'ok',
      diaStatus: hasDiagramDiff.value ? 'diff' : 'ok',
      hasAnyDiff: hasStandard.value && (cutDiffCount.value > 0 || elDiffCount.value > 0 || relDiffCount.value > 0 || hasDiagramDiff.value)
    })
  },
  { immediate: true }
)

watch(() => [props.studentAnswer, props.standardAnswer, props.sourceText], () => {
  clearSelection()
  expandedStdRefs.value = {}
  if (!hasStandard.value) onlyDiff.value = false
})

function overlapsOfStu(stuIdx) {
  const stu = studentModel.value.segments.find((s) => s.index === stuIdx)
  if (!stu || !standardModel.value) return []
  return standardModel.value.segments.filter((s) => s.end > stu.start && s.start < stu.end)
}

function overlapsOfStd(stdIdx) {
  if (!standardModel.value) return []
  const std = standardModel.value.segments.find((s) => s.index === stdIdx)
  if (!std) return []
  return studentModel.value.segments.filter((s) => s.end > std.start && s.start < std.end)
}

function clearSelection() {
  activeSelectionKey.value = null
  activeRelIdx.value = null
  activeStuSegs.value = []
  activeStdSegs.value = []
}

function scrollActivePaperIntoView() {
  nextTick(() => {
    const sheet = paperRef.value
    if (!sheet) return
    const firstActive = sheet.querySelector('.seg-active, .seg-std-focus')
    if (firstActive && typeof firstActive.scrollIntoView === 'function') {
      firstActive.scrollIntoView({ block: 'nearest', behavior: 'smooth' })
    }
  })
}

function selectStuSegment(idx) {
  const key = `stu:${idx}`
  if (activeSelectionKey.value === key) {
    clearSelection()
    return
  }
  activeSelectionKey.value = key
  activeRelIdx.value = null
  activeStuSegs.value = [idx]
  activeStdSegs.value = hasStandard.value ? overlapsOfStu(idx).map((s) => s.index) : []
  scrollActivePaperIntoView()
}

function selectStdSegment(stdIdx) {
  if (!hasStandard.value) return
  const key = `std:${stdIdx}`
  if (activeSelectionKey.value === key) {
    clearSelection()
    return
  }
  activeSelectionKey.value = key
  activeRelIdx.value = null
  activeStdSegs.value = [stdIdx]
  activeStuSegs.value = overlapsOfStd(stdIdx).map((s) => s.index)
  scrollActivePaperIntoView()
}

function selectRelationRow(relIdx, stuOnlyIdx = null, stdOnlyIdx = null) {
  const row = relRows.value[relIdx]
  if (!row) return
  const nextKey = stuOnlyIdx != null
    ? `rel:${relIdx}:stu:${stuOnlyIdx}`
    : (stdOnlyIdx != null ? `rel:${relIdx}:std:${stdOnlyIdx}` : `rel:${relIdx}`)
  if (activeSelectionKey.value === nextKey) {
    clearSelection()
    return
  }
  activeSelectionKey.value = nextKey
  activeRelIdx.value = relIdx
  if (stuOnlyIdx != null) {
    activeStuSegs.value = [stuOnlyIdx]
    activeStdSegs.value = hasStandard.value ? overlapsOfStu(stuOnlyIdx).map((s) => s.index) : []
  } else if (stdOnlyIdx != null && hasStandard.value) {
    activeStdSegs.value = [stdOnlyIdx]
    activeStuSegs.value = overlapsOfStd(stdOnlyIdx).map((s) => s.index)
  } else {
    activeStuSegs.value = row.stuSegIndexes.slice()
    activeStdSegs.value = hasStandard.value ? row.stdSegIndexes.slice() : []
  }
  scrollActivePaperIntoView()
}

function toggleStdRepeatRef(refKey, stdIdx) {
  const next = { ...expandedStdRefs.value }
  if (next[refKey]) {
    delete next[refKey]
    activeStdSegs.value = activeStdSegs.value.filter((x) => x !== stdIdx)
  } else {
    next[refKey] = true
    activeStdSegs.value = [stdIdx]
  }
  expandedStdRefs.value = next
}

// 左侧原文高亮及切分标志
const paperNodes = computed(() => {
  const stuSet = new Set(activeStuSegs.value)
  const stdSet = new Set(hasStandard.value ? activeStdSegs.value : [])
  const stdCuts = new Set(standardModel.value?.cutIndexes || [])
  const segRowMap = new Map(segElRows.value.map((r) => [r.idx, r]))
  const segs = studentModel.value.segments

  return segs.map((seg, i) => {
    const row = segRowMap.get(seg.index)
    const hasDiff = hasStandard.value && currentTab.value === 'segEl' && !!row && (row.cutStatus !== 'ok' || row.elStatus !== 'ok')
    const isActive = stuSet.has(seg.index)
    const stdMatches = stdSet.size && standardModel.value
      ? standardModel.value.segments.filter((s) => stdSet.has(s.index) && s.end > seg.start && s.start < seg.end)
      : []
    const isCutEnd = i < segs.length - 1
    const cutMatched = hasStandard.value && stdCuts.has(seg.end)
    return {
      seg,
      hasDiff,
      isActive,
      stdMatches,
      showCutAfter: isCutEnd,
      cutOrder: i + 1,
      cutClass: !hasStandard.value ? 'cut-plain' : (cutMatched ? 'cut-ok' : 'cut-extra'),
      cutText: !hasStandard.value ? `✂ ${i + 1}` : (cutMatched ? `✂ ${i + 1} ✓` : `✂ ${i + 1} 切分过多`)
    }
  })
})

function statusClassOf(st) {
  if (st === 'ok') return 'st-ok'
  if (st === 'miss') return 'st-miss'
  if (st === 'neutral') return 'st-neutral'
  return 'st-err'
}

// 图示相关辅助
function circledNum(num) {
  const n = Number(num)
  if (n >= 1 && n <= 20) return String.fromCharCode(9311 + n)
  return String(num)
}

const studentDiagramSegments = computed(() => studentModel.value.segments.map((seg) => ({
  id: seg.propLabel || `SEG${seg.index}`,
  text: seg.text || '',
  type: seg.elementType || '',
  proposition: seg.isProp !== false
})))

const standardDiagramSegments = computed(() => (standardModel.value?.segments || []).map((seg) => ({
  id: seg.propLabel || `SEG${seg.index}`,
  text: seg.text || '',
  type: seg.elementType || '',
  proposition: seg.isProp !== false
})))

const standardDisplayIdMap = computed(() => {
  const map = {}
  for (const seg of standardModel.value?.segments || []) {
    if (seg.propLabel) map[seg.propLabel] = circledNum(seg.index)
  }
  return map
})

const studentNodeStatusMap = computed(() => {
  if (!hasStandard.value) return {}
  const map = {}
  for (const r of segElRows.value) {
    const id = r.stu?.propLabel
    if (!id) continue
    if (r.cutStatus === 'ok' && r.elStatus === 'ok') map[id] = 'ok'
    else if (r.cutStatus !== 'ok') map[id] = 'cut_err'
    else map[id] = 'el_err'
  }
  return map
})

const standardNodeStatusMap = computed(() => {
  if (!hasStandard.value) return {}
  const map = {}
  for (const seg of standardModel.value?.segments || []) {
    if (!seg.propLabel) continue
    const peer = studentModel.value.segments.find((s) => s.start === seg.start && s.end === seg.end && s.elementType === seg.elementType)
    map[seg.propLabel] = peer ? 'ok' : ''
  }
  return map
})

// 将学生节点对齐到标准图节点坐标（参考上游布局底稿覆盖逻辑）
const displayedStudentDiagrams = computed(() => {
  const list = studentDiagrams.value
  if (!hasStandard.value || diagramLayoutMode.value !== 'aligned' || !standardDiagrams.value.length) {
    return list
  }
  const stdDg = standardDiagrams.value[0]
  if (!stdDg || !Array.isArray(stdDg.nodes)) return list
  const stdPosById = Object.fromEntries(stdDg.nodes.map((n) => [String(n.id), n]))

  return list.map((dg) => {
    const groupedCount = new Map()
    const nodes = (dg.nodes || []).map((node) => {
      const stuSeg = studentModel.value.segments.find((s) => s.propLabel === node.id)
      if (!stuSeg) return node
      const hitStd = (standardModel.value?.segments || []).find((s) => s.end > stuSeg.start && s.start < stuSeg.end)
      const targetPos = hitStd && stdPosById[hitStd.propLabel]
      if (!targetPos) return node
      const bucketKey = hitStd.propLabel
      const slot = groupedCount.get(bucketKey) || 0
      groupedCount.set(bucketKey, slot + 1)
      return {
        ...node,
        x: Math.round(Number(targetPos.x) + (slot === 0 ? 0 : slot * 140)),
        y: Math.round(Number(targetPos.y) + (slot === 0 ? 0 : 38))
      }
    })
    const nodePos = Object.fromEntries(nodes.map((n) => [n.id, n]))
    const relNodes = (dg.relNodes || []).map((rn) => {
      const connected = (dg.edges || [])
        .filter((e) => e.from === rn.id || e.to === rn.id)
        .map((e) => (e.from === rn.id ? e.to : e.from))
        .map((id) => nodePos[id])
        .filter(Boolean)
      if (!connected.length) return rn
      const cx = connected.reduce((sum, n) => sum + Number(n.x || 0), 0) / connected.length
      const cy = connected.reduce((sum, n) => sum + Number(n.y || 0), 0) / connected.length
      return { ...rn, x: Math.round(cx), y: Math.round(cy) - 86 }
    })
    return { ...dg, nodes, relNodes }
  })
})

const activeStudentDiagramNodeIds = computed(() => {
  const set = new Set(activeStuSegs.value)
  return studentModel.value.segments.filter((s) => set.has(s.index) && s.propLabel).map((s) => s.propLabel)
})

const activeStandardDiagramNodeIds = computed(() => {
  if (!hasStandard.value || !standardModel.value) return []
  const set = new Set(activeStdSegs.value)
  return standardModel.value.segments.filter((s) => set.has(s.index) && s.propLabel).map((s) => s.propLabel)
})

function isRelChipActive(relIdx) {
  if (activeRelIdx.value !== null) return activeRelIdx.value === relIdx
  const row = relRows.value[relIdx]
  if (!row || !activeStuSegs.value.length) return false
  return row.stuSegIndexes.length >= 2 && row.stuSegIndexes.every((idx) => activeStuSegs.value.includes(idx))
}

const activeStudentRelIds = computed(() => {
  const ids = []
  studentModel.value.relations.forEach((rel) => {
    const rowIdx = relRows.value.findIndex((r) => r.stu && r.stu.id === rel.id)
    if (rowIdx >= 0 && isRelChipActive(rowIdx)) ids.push(rel.id)
  })
  return ids
})

const activeStandardRelIds = computed(() => {
  if (!standardModel.value) return []
  const ids = []
  standardModel.value.relations.forEach((rel) => {
    const rowIdx = relRows.value.findIndex((r) => r.std && r.std.id === rel.id)
    if (rowIdx >= 0 && isRelChipActive(rowIdx)) ids.push(rel.id)
  })
  return ids
})

const studentDiagramChips = computed(() => studentModel.value.relations.map((rel) => {
  const rowIdx = relRows.value.findIndex((r) => r.stu && r.stu.id === rel.id)
  const name = relationNameMap.value[String(rel.type || '').toUpperCase()] || '关系'
  return {
    rowIdx,
    id: rel.id,
    label: `${name} ${rel.formal || ''}`,
    active: rowIdx >= 0 && isRelChipActive(rowIdx)
  }
}))

const standardDiagramChips = computed(() => (standardModel.value?.relations || []).map((rel) => {
  const rowIdx = relRows.value.findIndex((r) => r.std && r.std.id === rel.id)
  const name = relationNameMap.value[String(rel.type || '').toUpperCase()] || '关系'
  const mappedMembers = (rel.members || []).map((m) => standardDisplayIdMap.value[String(m).toUpperCase()] || m)
  const formula = rel.type ? `${rel.type}(${mappedMembers.join(', ')})` : rel.formal
  return {
    rowIdx,
    id: rel.id,
    label: `${name} ${formula}`,
    active: rowIdx >= 0 && isRelChipActive(rowIdx)
  }
}))

function onStudentNodeClick(node) {
  const seg = studentModel.value.segments.find((s) => s.propLabel === node?.id)
  if (seg) selectStuSegment(seg.index)
}

function onStandardNodeClick(node) {
  const seg = (standardModel.value?.segments || []).find((s) => s.propLabel === node?.id)
  if (seg) selectStdSegment(seg.index)
}

function onStudentRelClick(relNode) {
  const rowIdx = relRows.value.findIndex((r) => r.stu && r.stu.id === relNode?.id)
  if (rowIdx >= 0) selectRelationRow(rowIdx, null, null)
}

function onStandardRelClick(relNode) {
  const rowIdx = relRows.value.findIndex((r) => r.std && r.std.id === relNode?.id)
  if (rowIdx >= 0) selectRelationRow(rowIdx, null, null)
}

const diagramSelectionSummary = computed(() => {
  const stuItems = activeStuSegs.value
    .map((idx) => studentModel.value.segments.find((s) => s.index === idx))
    .filter(Boolean)
  const stdItems = hasStandard.value && standardModel.value
    ? activeStdSegs.value
      .map((idx) => standardModel.value.segments.find((s) => s.index === idx))
      .filter(Boolean)
    : []
  if (!stuItems.length && !stdItems.length) return null
  return { stuItems, stdItems }
})
</script>

<template>
  <div class="inline-review-root">
    <el-collapse
      v-if="fullDocumentText && sourceText && fullDocumentText !== sourceText"
      class="full-doc-collapse"
    >
      <el-collapse-item :title="`查看完整文书原文：${documentTitle || '裁判文书'}`" name="full">
        <div class="doc-text">{{ fullDocumentText }}</div>
      </el-collapse-item>
    </el-collapse>

    <div v-if="!hasSource" class="final-main no-source-fallback">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="该题未绑定裁判文书原文，以下按结构化文本核对"
        style="margin-bottom: 12px;"
      />
      <table class="diff-table">
        <thead>
          <tr>
            <th style="width: 110px;">维度</th>
            <th>我的作答</th>
            <th v-if="hasStandard">标准答案</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td><b>切分</b></td>
            <td>{{ studentModel.payload.cut || '—' }}</td>
            <td v-if="hasStandard">{{ standardModel?.payload?.cut || '—' }}</td>
          </tr>
          <tr v-if="dimensions.element">
            <td><b>要素</b></td>
            <td>{{ studentModel.payload.element || '—' }}</td>
            <td v-if="hasStandard">{{ standardModel?.payload?.element || '—' }}</td>
          </tr>
          <tr v-if="dimensions.relation">
            <td><b>关系</b></td>
            <td>{{ studentModel.payload.relation || '—' }}</td>
            <td v-if="hasStandard">{{ standardModel?.payload?.relation || '—' }}</td>
          </tr>
        </tbody>
      </table>
    </div>

    <template v-else>
      <div v-if="docCollapsed" class="collapsed-outer-bar">
        <button type="button" class="source-collapse-btn" @click="docCollapsed = false">展开文书原文</button>
      </div>

      <div class="compare-layout">
        <aside class="source-panel" :class="{ collapsed: docCollapsed }">
          <div class="source-head">
            <span class="source-title">{{ documentTitle ? `原文 · ${documentTitle}` : '裁判文书原文' }}</span>
            <button type="button" class="source-collapse-btn" @click="docCollapsed = true">收起原文</button>
          </div>
          <div class="source-collapsed-rail" @click="docCollapsed = false">展开文书原文</div>
          <div class="source-body">
            <div ref="paperRef" class="paper-sheet">
              <template v-for="node in paperNodes" :key="node.seg.index">
                <span
                  class="seg-span"
                  :class="{
                    'seg-diff': node.hasDiff,
                    'seg-active': node.isActive,
                    'seg-std-focus': node.stdMatches.length > 0
                  }"
                  @click="selectStuSegment(node.seg.index)"
                >
                  <span v-if="node.isActive" class="paper-prop-tag">{{ node.seg.propLabel }}</span>
                  <template v-if="node.stdMatches.length && (currentTab === 'relation' || currentTab === 'diagram')">
                    <span v-for="m in node.stdMatches" :key="'m-' + m.index" class="paper-std-tag">{{ m.index }}</span>
                  </template>
                  {{ node.seg.text }}
                </span>
                <span v-if="node.showCutAfter" class="cut-marker" :class="node.cutClass">{{ node.cutText }}</span>
              </template>
            </div>
          </div>
        </aside>

        <div class="final-main">
          <div class="tabs-bar">
            <div class="tab-btns">
              <button
                v-for="tab in visibleTabs"
                :key="tab.key"
                type="button"
                class="tab-btn"
                :class="{ active: currentTab === tab.key }"
                :title="tab.tip"
                @click="switchTab(tab.key)"
              >
                <span>{{ tab.label }}</span>
                <span v-if="tab.hasDiff" class="tab-dot" :title="tab.tip" />
              </button>
            </div>

            <div class="tabs-right">
              <label v-if="hasStandard && currentTab !== 'diagram'" class="filter-diff-label">
                <input v-model="onlyDiff" type="checkbox" class="filter-diff-check" />
                只看有差异项
              </label>

              <template v-if="currentTab === 'segEl'">
                <button v-if="aiReviewAllowed" type="button" class="ai-sec-btn" @click="emit('ask-ai', 'cut')">✨ AI 解析切分</button>
                <el-tooltip v-else :content="aiReviewBlockedText" placement="top">
                  <button type="button" class="ai-sec-btn disabled" disabled>✨ AI 解析切分</button>
                </el-tooltip>

                <template v-if="dimensions.element">
                  <button v-if="aiReviewAllowed" type="button" class="ai-sec-btn" @click="emit('ask-ai', 'element')">✨ AI 解析要素</button>
                  <el-tooltip v-else :content="aiReviewBlockedText" placement="top">
                    <button type="button" class="ai-sec-btn disabled" disabled>✨ AI 解析要素</button>
                  </el-tooltip>
                </template>
              </template>

              <template v-else-if="currentTab === 'relation'">
                <button v-if="aiReviewAllowed" type="button" class="ai-sec-btn" @click="emit('ask-ai', 'relation')">✨ AI 解析关系</button>
                <el-tooltip v-else :content="aiReviewBlockedText" placement="top">
                  <button type="button" class="ai-sec-btn disabled" disabled>✨ AI 解析关系</button>
                </el-tooltip>
              </template>

              <template v-else-if="currentTab === 'diagram'">
                <button v-if="aiReviewAllowed" type="button" class="ai-sec-btn" @click="emit('ask-ai', 'diagram')">✨ AI 解析图示</button>
                <el-tooltip v-else :content="aiReviewBlockedText" placement="top">
                  <button type="button" class="ai-sec-btn disabled" disabled>✨ AI 解析图示</button>
                </el-tooltip>
              </template>
            </div>
          </div>

          <!-- Tab 1：切分与要素 -->
          <div v-if="currentTab === 'segEl'">
            <table class="diff-table">
              <thead>
                <tr>
                  <th style="width: 68px;">编号</th>
                  <th>我的切分{{ dimensions.element ? '与要素' : '' }}</th>
                  <th v-if="hasStandard">标准切分{{ dimensions.element ? '与要素' : '' }}</th>
                  <th style="width: 112px;">切分结果</th>
                  <th v-if="dimensions.element" style="width: 96px;">要素结果</th>
                </tr>
              </thead>
              <tbody>
                <tr v-if="!segElDecoratedRows.length">
                  <td :colspan="hasStandard ? (dimensions.element ? 5 : 4) : (dimensions.element ? 4 : 3)" class="cell-empty">
                    {{ onlyDiff ? '当前所有切分与要素均与标准答案一致。' : '暂无切分内容' }}
                  </td>
                </tr>
                <tr
                  v-for="r in segElDecoratedRows"
                  :key="r.idx"
                  :class="{
                    'row-diff': hasStandard && (r.cutStatus !== 'ok' || (dimensions.element && r.elStatus !== 'ok')),
                    'row-active': activeStuSegs.includes(r.idx)
                  }"
                  @click="selectStuSegment(r.idx)"
                >
                  <td><span class="idx-pill">{{ r.stu.propLabel }}</span></td>
                  <td>
                    <div class="seg-cell-text">{{ r.stu.text }}</div>
                    <div v-if="dimensions.element && r.stu.elementType">
                      <span class="el-badge" :class="{ err: hasStandard && r.elStatus === 'err' }">{{ r.stu.elementType }}</span>
                    </div>
                  </td>
                  <td v-if="hasStandard">
                    <span v-if="!r.overlaps.length" class="cell-muted">—</span>
                    <div v-else>
                      <div v-for="ov in r.overlaps" :key="ov.refKey" class="std-seg-line">
                        <template v-if="ov.isRepeat">
                          <div class="std-repeat-wrap">
                            <button
                              type="button"
                              class="std-repeat-ref"
                              :title="`点击${expandedStdRefs[ov.refKey] ? '收起' : '展开'}标准第 ${ov.seg.index} 段：${ov.seg.text}`"
                              @click.stop="toggleStdRepeatRef(ov.refKey, ov.seg.index)"
                            >
                              <span>同上面第</span>
                              <span class="std-num-circle inline">{{ ov.seg.index }}</span>
                              <span>段</span>
                              <span class="repeat-arrow">{{ expandedStdRefs[ov.refKey] ? '▴' : '▾' }}</span>
                            </button>
                            <div v-if="expandedStdRefs[ov.refKey]" class="std-expanded-quote">
                              <span class="std-num-circle">{{ ov.seg.index }}</span>
                              <div>
                                <div>{{ ov.seg.text }}</div>
                                <div v-if="dimensions.element && ov.seg.elementType" style="margin-top: 4px;">
                                  <span class="el-badge">{{ ov.seg.elementType }}</span>
                                </div>
                              </div>
                            </div>
                          </div>
                        </template>
                        <template v-else>
                          <span class="std-num-circle">{{ ov.seg.index }}</span>
                          <div>
                            <div class="seg-cell-text">{{ ov.seg.text }}</div>
                            <div v-if="dimensions.element && ov.seg.elementType">
                              <span class="el-badge">{{ ov.seg.elementType }}</span>
                            </div>
                          </div>
                        </template>
                      </div>
                    </div>
                  </td>
                  <td><span class="status-pill" :class="statusClassOf(r.cutStatus)">{{ r.cutLabel }}</span></td>
                  <td v-if="dimensions.element"><span class="status-pill" :class="statusClassOf(r.elStatus)">{{ r.elLabel }}</span></td>
                </tr>
              </tbody>
            </table>
          </div>

          <!-- Tab 2：关系 -->
          <div v-else-if="currentTab === 'relation'">
            <table class="diff-table">
              <thead>
                <tr>
                  <th style="width: 122px;">关系类型</th>
                  <th>我的关系</th>
                  <th v-if="hasStandard">标准关系（按原文对照）</th>
                  <th style="width: 112px;">对比结果</th>
                </tr>
              </thead>
              <tbody>
                <tr v-if="!filteredRelRows.length">
                  <td :colspan="hasStandard ? 4 : 3" class="cell-empty">
                    {{ onlyDiff ? '当前所有关系均与标准答案一致，无差异项。' : '暂无关系标注' }}
                  </td>
                </tr>
                <tr
                  v-for="r in filteredRelRows"
                  :key="'rel-' + r._relIdx"
                  :class="{
                    'row-diff': r.status === 'err',
                    'row-active': (activeRelIdx !== null && activeRelIdx === r._relIdx)
                      || (activeRelIdx === null && activeStuSegs.length > 0 && r.stuSegIndexes.some((idx) => activeStuSegs.includes(idx)))
                  }"
                  @click="selectRelationRow(r._relIdx, null, null)"
                >
                  <td><span class="el-badge">{{ r.typeLabel }}</span></td>
                  <td>
                    <template v-if="r.stu">
                      <div class="rel-formula">{{ r.stu.formal }}</div>
                      <div class="rel-members">
                        <span
                          v-for="(m, mi) in r.stu.resolvedMembers"
                          :key="mi"
                          class="rel-member-item"
                          :class="{
                            'member-active': activeRelIdx !== null
                              && activeRelIdx === r._relIdx
                              && m.segIndex != null
                              && activeStuSegs.includes(m.segIndex)
                          }"
                          @click.stop="m.segIndex != null ? selectRelationRow(r._relIdx, m.segIndex, null) : selectRelationRow(r._relIdx)"
                        >
                          <b>{{ m.id }}:</b>
                          <span>{{ m.text || '（未找到对应段落）' }}</span>
                        </span>
                      </div>
                    </template>
                    <span v-else class="cell-muted">—</span>
                  </td>
                  <td v-if="hasStandard">
                    <template v-if="r.std">
                      <div class="rel-formula">{{ r.std.formal }}</div>
                      <div class="rel-members">
                        <span
                          v-for="(m, mi) in r.std.resolvedMembers"
                          :key="mi"
                          class="rel-member-item"
                          :class="{
                            'member-active': activeRelIdx !== null
                              && activeRelIdx === r._relIdx
                              && m.segIndex != null
                              && activeStdSegs.includes(m.segIndex)
                          }"
                          @click.stop="m.segIndex != null ? selectRelationRow(r._relIdx, null, m.segIndex) : selectRelationRow(r._relIdx)"
                        >
                          <span v-if="m.segIndex != null" class="std-num-circle inline small">{{ m.segIndex }}</span>
                          <b v-else>{{ m.id }}:</b>
                          <span>{{ m.text || '（未找到对应段落）' }}</span>
                        </span>
                      </div>
                    </template>
                    <span v-else class="cell-muted">—</span>
                  </td>
                  <td><span class="status-pill" :class="statusClassOf(r.status)">{{ r.label }}</span></td>
                </tr>
              </tbody>
            </table>
          </div>

          <!-- Tab 3：论证图示 -->
          <div v-else-if="currentTab === 'diagram'">
            <div v-if="hasStandard" class="diagram-layout-bar">
              <div class="layout-seg" title="图示结构不变，仅切换节点排列方式便于对照">
                <button
                  type="button"
                  class="layout-seg-btn"
                  :class="{ active: diagramLayoutMode === 'mine' }"
                  @click="diagramLayoutMode = 'mine'"
                >原始作答布局</button>
                <button
                  type="button"
                  class="layout-seg-btn"
                  :class="{ active: diagramLayoutMode === 'aligned' }"
                  @click="diagramLayoutMode = 'aligned'"
                >按标准对齐位置</button>
              </div>
            </div>

            <div class="diagram-grid" :class="{ single: !hasStandard }">
              <div class="diagram-card">
                <div class="diagram-card-head">
                  <span>我的论证图示</span>
                  <span class="status-pill" :class="hasStandard && hasDiagramDiff ? 'st-err' : 'st-neutral'">
                    {{ studentDiagrams[0]?.nodes?.length || 0 }} 节点{{ hasStandard ? (hasDiagramDiff ? ' · 有差异' : ' · 一致') : '' }}
                  </span>
                </div>
                <div v-if="studentDiagramChips.length" class="resolved-relations">
                  <span class="resolved-rel-label">图示结构</span>
                  <button
                    v-for="c in studentDiagramChips"
                    :key="c.id"
                    type="button"
                    class="resolved-rel-chip"
                    :class="{ active: c.active }"
                    @click="c.rowIdx >= 0 && selectRelationRow(c.rowIdx, null, null)"
                  >{{ c.label }}</button>
                </div>
                <ArgumentDiagram
                  :diagrams="displayedStudentDiagrams"
                  :segments="studentDiagramSegments"
                  :rules="guideContent?.diagramRules || null"
                  :active-node-ids="activeStudentDiagramNodeIds"
                  :active-rel-ids="activeStudentRelIds"
                  :node-status-map="studentNodeStatusMap"
                  readonly
                  compact
                  @node-click="onStudentNodeClick"
                  @rel-click="onStudentRelClick"
                />
              </div>

              <div v-if="hasStandard" class="diagram-card">
                <div class="diagram-card-head">
                  <span>标准论证图示</span>
                  <span class="status-pill st-miss">{{ standardDiagrams[0]?.nodes?.length || 0 }} 节点 · 标准答案</span>
                </div>
                <div v-if="standardDiagramChips.length" class="resolved-relations">
                  <span class="resolved-rel-label">图示结构</span>
                  <button
                    v-for="c in standardDiagramChips"
                    :key="c.id"
                    type="button"
                    class="resolved-rel-chip"
                    :class="{ active: c.active }"
                    @click="c.rowIdx >= 0 && selectRelationRow(c.rowIdx, null, null)"
                  >{{ c.label }}</button>
                </div>
                <ArgumentDiagram
                  :diagrams="standardDiagrams"
                  :segments="standardDiagramSegments"
                  :rules="guideContent?.diagramRules || null"
                  :active-node-ids="activeStandardDiagramNodeIds"
                  :active-rel-ids="activeStandardRelIds"
                  :node-status-map="standardNodeStatusMap"
                  :display-id-map="standardDisplayIdMap"
                  readonly
                  compact
                  @node-click="onStandardNodeClick"
                  @rel-click="onStandardRelClick"
                />
              </div>
            </div>

            <div v-if="diagramSelectionSummary" class="diagram-selection-bar">
              <div class="diagram-sel-group">
                <span v-for="s in diagramSelectionSummary.stuItems" :key="'ds-' + s.index" class="sel-frag">
                  <span class="idx-pill small">{{ s.propLabel }}</span>
                  <span>{{ s.text }}</span>
                </span>
                <span v-if="diagramSelectionSummary.stdItems.length" class="sel-std-wrap">
                  <span>对照标准：</span>
                  <span v-for="s in diagramSelectionSummary.stdItems" :key="'dstd-' + s.index" class="std-num-circle inline small">{{ s.index }}</span>
                </span>
              </div>
              <button type="button" class="diagram-sel-clear" @click="clearSelection">取消选中</button>
            </div>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.inline-review-root {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.full-doc-collapse {
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 0 14px;
  background: #fff;
}
.doc-text {
  white-space: pre-wrap;
  word-break: break-word;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.7;
}
.collapsed-outer-bar {
  display: flex;
  justify-content: flex-start;
}
.compare-layout {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}
.source-panel {
  width: 390px;
  flex: none;
  position: sticky;
  top: 0;
  background: var(--surface, #fffdf9);
  border: 1px solid var(--line);
  border-radius: 12px;
  overflow: hidden;
  transition: width 0.2s ease;
}
.source-panel.collapsed {
  width: 44px;
}
.source-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  background: #faf7f0;
  border-bottom: 1px solid var(--line);
}
.source-panel.collapsed .source-head {
  display: none;
}
.source-title {
  font-weight: 700;
  font-size: 13.5px;
  color: var(--ink);
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.source-collapse-btn {
  appearance: none;
  cursor: pointer;
  padding: 3px 9px;
  border-radius: 6px;
  border: 1px solid #d6cdbc;
  background: #fff;
  color: var(--ink-2);
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
  flex: none;
}
.source-collapse-btn:hover { background: #f3ece0; }
.source-collapsed-rail {
  display: none;
  flex-direction: column;
  align-items: center;
  padding: 14px 0;
  gap: 8px;
  cursor: pointer;
  color: var(--muted);
  font-size: 12px;
  writing-mode: vertical-rl;
  letter-spacing: 2px;
  width: 100%;
}
.source-panel.collapsed .source-body { display: none; }
.source-panel.collapsed .source-collapsed-rail { display: flex; }

.paper-sheet {
  padding: 14px 16px;
  max-height: 62vh;
  overflow: auto;
  background: #fffdf8;
  font-size: 14.5px;
  line-height: 2.0;
  color: #211e19;
}
.seg-span {
  padding: 2px 3px;
  border-radius: 4px;
  cursor: pointer;
  transition: background 0.15s ease, box-shadow 0.15s ease;
}
.seg-span:hover { background: #f3ece0; }
.seg-span.seg-diff { background: rgba(254, 226, 226, 0.45); }
.seg-span.seg-std-focus { background: rgba(219, 234, 254, 0.48); box-shadow: inset 0 -2px 0 #2563eb; }
.seg-span.seg-active { background: #f7ead6; box-shadow: inset 0 -2.5px 0 var(--accent); }
.seg-span.seg-diff.seg-active { background: #fee2e2; box-shadow: inset 0 -2.5px 0 #b91c1c; }
.seg-span.seg-active.seg-std-focus { background: #efe7dc; box-shadow: inset 0 -2.5px 0 #2563eb; }

.paper-prop-tag {
  display: inline-block;
  margin-right: 3px;
  padding: 0 5px;
  border-radius: 4px;
  font-size: 10.5px;
  font-weight: 700;
  vertical-align: 1px;
  background: #1f1d1a;
  color: #fff;
}
.paper-std-tag {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 15px;
  height: 15px;
  margin-right: 3px;
  border-radius: 50%;
  border: 1.5px solid #2563eb;
  background: #eff6ff;
  color: #1d4ed8;
  font-size: 10px;
  font-weight: 700;
  vertical-align: 1px;
}

.cut-marker {
  display: inline-flex;
  align-items: center;
  margin: 0 4px;
  padding: 0 6px;
  height: 20px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 700;
  vertical-align: middle;
  user-select: none;
}
.cut-ok { background: #f1faf4; color: #15803d; border: 1px solid #b7dfc4; }
.cut-extra { background: #fff5f5; color: #b91c1c; border: 1px solid #fecaca; }
.cut-plain { background: #f1ede4; color: #3a342b; border: 1px solid #d6cdbc; }

.final-main {
  flex: 1;
  min-width: 0;
  background: #fffdf9;
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 14px 16px;
}
.tabs-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  border-bottom: 1px solid var(--line);
  padding-bottom: 10px;
  margin-bottom: 12px;
}
.tab-btns { display: flex; flex-wrap: wrap; gap: 6px; }
.tab-btn {
  appearance: none;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 8px;
  border: 1px solid var(--line);
  background: #faf8f3;
  color: var(--ink-2);
  font-size: 13px;
  font-weight: 600;
}
.tab-btn.active { background: #1f1d1a; color: #fff; border-color: #1f1d1a; }
.tab-dot { width: 7px; height: 7px; border-radius: 50%; background: #ef4444; }
.tabs-right { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }

.filter-diff-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--ink-2);
  cursor: pointer;
  user-select: none;
}
.filter-diff-check {
  appearance: none;
  -webkit-appearance: none;
  width: 15px;
  height: 15px;
  margin: 0;
  border-radius: 4px;
  border: 1.5px solid #9c9488;
  background: #ffffff;
  display: inline-grid;
  place-content: center;
  cursor: pointer;
  flex: none;
}
.filter-diff-check:hover { border-color: #1f1d1a; }
.filter-diff-check:checked { background: #1f1d1a; border-color: #1f1d1a; }
.filter-diff-check:checked::after {
  content: "";
  width: 8px;
  height: 5px;
  border-left: 2px solid #ffffff;
  border-bottom: 2px solid #ffffff;
  transform: rotate(-45deg) translate(0.5px, -0.5px);
}

.ai-sec-btn {
  appearance: none;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 12px;
  border-radius: 8px;
  border: 1px solid #d7c3a8;
  background: #faf3e8;
  color: #6b4219;
  font-size: 12.5px;
  font-weight: 600;
}
.ai-sec-btn:hover:not(:disabled) { background: #f3e6d3; }
.ai-sec-btn.disabled { opacity: 0.55; cursor: not-allowed; }

.diff-table {
  width: 100%;
  border-collapse: collapse;
  border: 1px solid var(--line);
  border-radius: 8px;
  overflow: hidden;
  font-size: 13px;
  background: #fff;
}
.diff-table th {
  background: #faf7f0;
  color: var(--ink-2);
  font-weight: 700;
  text-align: left;
  padding: 9px 11px;
  border-bottom: 1px solid var(--line);
  border-right: 1px solid #eee7da;
  white-space: nowrap;
}
.diff-table th:last-child,
.diff-table td:last-child { border-right: 0; }
.diff-table td {
  padding: 10px 11px;
  border-bottom: 1px solid #f0eadf;
  border-right: 1px solid #f0eadf;
  vertical-align: top;
  color: var(--ink);
  line-height: 1.65;
  word-break: break-word;
}
.diff-table tr:last-child td { border-bottom: 0; }
.diff-table tbody tr { cursor: pointer; transition: background 0.12s ease; }
.diff-table tbody tr.row-diff { background: #fff9f9; }
.diff-table tbody tr.row-active { background: #f7efe2; }
.diff-table tbody tr:hover { background: #f5efe4; }

.cell-empty { text-align: center; color: var(--faint); padding: 20px !important; cursor: default; }
.cell-muted { color: var(--faint); }
.seg-cell-text { margin-bottom: 5px; }

.idx-pill {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 2px 8px;
  border-radius: 5px;
  background: #1f1d1a;
  color: #fff;
  font-size: 11.5px;
  font-weight: 700;
  white-space: nowrap;
}
.idx-pill.small { padding: 1px 6px; font-size: 11px; }

.el-badge {
  display: inline-block;
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 6px;
  background: #eef2ff;
  color: #1e3a8a;
  border: 1px solid #c7d2fe;
}
.el-badge.err { background: #fee2e2; color: #991b1b; border-color: #fecaca; }

.status-pill {
  display: inline-block;
  font-size: 11.5px;
  font-weight: 700;
  padding: 2px 8px;
  border-radius: 999px;
  white-space: nowrap;
}
.st-ok { background: #dcfce7; color: #166534; }
.st-err { background: #fee2e2; color: #991b1b; }
.st-miss { background: #dbeafe; color: #1e40af; }
.st-neutral { background: #f1ede4; color: #57534e; }

.std-seg-line { display: flex; align-items: flex-start; gap: 6px; }
.std-seg-line + .std-seg-line { margin-top: 6px; padding-top: 6px; border-top: 1px dashed #ece5d8; }
.std-num-circle {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  margin-top: 2px;
  border-radius: 50%;
  border: 1.5px solid #2563eb;
  background: #eff6ff;
  color: #1d4ed8;
  font-size: 11px;
  font-weight: 700;
  flex: none;
}
.std-num-circle.inline { margin-top: 0; }
.std-num-circle.inline.small { width: 16px; height: 16px; font-size: 10px; margin-top: 2px; }

.std-repeat-wrap { display: flex; flex-direction: column; align-items: flex-start; gap: 6px; width: 100%; }
.std-repeat-ref {
  appearance: none;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12.5px;
  color: var(--ink-2);
  background: #f5f1e8;
  border: 1px solid #dfd6c3;
  padding: 2px 9px;
  border-radius: 6px;
}
.std-repeat-ref:hover { background: #ece5d5; border-color: #c8bc9f; }
.repeat-arrow { font-size: 11px; color: var(--muted); margin-left: 2px; }
.std-expanded-quote {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  width: 100%;
  padding: 7px 10px;
  border-radius: 7px;
  background: #f4f8ff;
  border: 1px solid #bfdbfe;
  font-size: 13px;
  line-height: 1.65;
  color: var(--ink);
}

.rel-formula {
  display: inline-block;
  font-family: ui-monospace, monospace;
  font-weight: 700;
  font-size: 13px;
  background: rgba(0, 0, 0, 0.05);
  padding: 2px 7px;
  border-radius: 5px;
  margin-bottom: 5px;
}
.rel-members { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--ink-2); }
.rel-member-item {
  display: inline-flex;
  align-items: flex-start;
  gap: 4px;
  padding: 2px 5px;
  border-radius: 5px;
  cursor: pointer;
  transition: background 0.12s ease;
}
.rel-member-item:hover { background: rgba(139, 94, 52, 0.1); }
.rel-member-item.member-active { background: #f5e7d0; }
.rel-members b { color: var(--accent); margin-right: 2px; }

.diagram-layout-bar {
  display: flex;
  justify-content: flex-end;
  margin-bottom: 10px;
}
.layout-seg {
  display: inline-flex;
  padding: 2px;
  border-radius: 7px;
  border: 1px solid #ddd4c3;
  background: #f1ede4;
  gap: 2px;
}
.layout-seg-btn {
  appearance: none;
  cursor: pointer;
  border: 0;
  background: transparent;
  color: var(--muted);
  font-size: 11.5px;
  font-weight: 600;
  padding: 3px 10px;
  border-radius: 5px;
}
.layout-seg-btn.active { background: #fff; color: var(--ink); box-shadow: 0 1px 2px rgba(31, 29, 26, 0.1); }

.diagram-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.diagram-grid.single { grid-template-columns: 1fr; }
.diagram-card { border: 1px solid var(--line); border-radius: 10px; padding: 10px; background: #fffdf9; min-width: 0; }
.diagram-card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12.5px;
  font-weight: 700;
  margin-bottom: 8px;
  padding-bottom: 6px;
  border-bottom: 1px dashed var(--line);
}
.resolved-relations { display: flex; flex-wrap: wrap; align-items: center; gap: 5px; margin-bottom: 8px; }
.resolved-rel-label { font-size: 11.5px; color: var(--faint); margin-right: 2px; }
.resolved-rel-chip {
  appearance: none;
  cursor: pointer;
  padding: 2px 8px;
  border-radius: 6px;
  border: 1px solid #ddd4c3;
  background: #fff;
  color: var(--ink-2);
  font-size: 11.5px;
  font-weight: 600;
}
.resolved-rel-chip:hover { background: #f5efe4; border-color: #bca98c; }
.resolved-rel-chip.active { background: #1f1d1a; color: #fff; border-color: #1f1d1a; }

.diagram-selection-bar {
  margin-top: 10px;
  padding: 9px 12px;
  border-radius: 8px;
  border: 1px solid #dfd6c3;
  background: #faf7f0;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12.5px;
  color: var(--ink-2);
}
.diagram-sel-group { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.sel-frag { display: inline-flex; align-items: center; gap: 6px; }
.sel-std-wrap { display: inline-flex; align-items: center; gap: 4px; color: var(--muted); }
.diagram-sel-clear {
  appearance: none;
  cursor: pointer;
  border: 1px solid #d6cdbc;
  background: #fff;
  color: var(--muted);
  border-radius: 6px;
  padding: 2px 8px;
  font-size: 11.5px;
}
.diagram-sel-clear:hover { color: var(--ink); border-color: #9c9488; }

@media (max-width: 1080px) {
  .compare-layout { flex-direction: column; }
  .source-panel { position: static; width: 100%; }
  .source-panel.collapsed { width: 100%; }
  .source-panel.collapsed .source-collapsed-rail { writing-mode: horizontal-tb; letter-spacing: 0; padding: 8px 12px; }
  .diagram-grid { grid-template-columns: 1fr; }
}
</style>
