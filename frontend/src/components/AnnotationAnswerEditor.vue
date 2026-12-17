<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import ArgumentDiagram from '@/components/ArgumentDiagram.vue'
import RelationExpression from '@/components/RelationExpression.vue'
import {
  autoPunctuationCuts,
  buildAutoDiagram,
  buildCutSegments,
  buildRelationObjects,
  formatElementLines,
  hydrateRangeTypesFromText,
  isMultiRelationCode,
  parseCutIndexes,
  parseElementTokens,
  parseRelationTokens
} from '@/utils/annotationAnswer'
import { normalizeGuideContent } from '@/utils/guide'

const props = defineProps({
  questionType: { type: String, default: '切割' },
  sourceText: { type: String, default: '' },
  documentTitle: { type: String, default: '' },
  caseNo: { type: String, default: '' },
  guideContent: { type: Object, default: null },
  allowAutoCut: { type: Boolean, default: true },
  showRawTab: { type: Boolean, default: true },
  readonly: { type: Boolean, default: false },
  cut: { type: String, default: '' },
  element: { type: String, default: '' },
  relation: { type: String, default: '' },
  diagram: { type: String, default: '' }
})

const emit = defineEmits([
  'update:cut',
  'update:element',
  'update:relation',
  'update:diagram',
  'stats'
])

const pdfScrollRef = ref(null)
const activeTab = ref('segments')
const selectedSegKey = ref('')
const rangeTypeMap = ref({})
const syncDiagramWithRelation = ref(true)

const normalizedGuide = computed(() => normalizeGuideContent(props.guideContent))
const nonPropOptions = computed(() => normalizedGuide.value.nonProps || [])
const propOptions = computed(() => normalizedGuide.value.props || [])
const relationOptions = computed(() => normalizedGuide.value.relations || [])
const nonPropCodeSet = computed(() => new Set(nonPropOptions.value.map((item) => item.code)))

const relationNames = computed(() =>
  Object.fromEntries(relationOptions.value.map((item) => [String(item.code || '').toUpperCase(), item.name || item.code]))
)
const segmentTypeNames = computed(() =>
  Object.fromEntries([...nonPropOptions.value, ...propOptions.value].map((item) => [item.code, item.name || item.code]))
)

const needElement = computed(() => ['要素标注', '关系标注', '综合标注'].includes(props.questionType))
const needRelation = computed(() => ['关系标注', '综合标注'].includes(props.questionType))
const needDiagram = computed(() => props.questionType === '综合标注')

const text = computed(() => String(props.sourceText || ''))
const hasSource = computed(() => text.value.length > 0)

const cutIndexes = computed(() => parseCutIndexes(props.cut, text.value.length))
const cutSet = computed(() => new Set(cutIndexes.value))

watch(
  [text, () => props.cut, () => props.element, nonPropCodeSet],
  ([src, cutRaw, elRaw, nonProps]) => {
    if (!src) {
      rangeTypeMap.value = {}
      return
    }
    const cuts = parseCutIndexes(cutRaw, src.length)
    rangeTypeMap.value = hydrateRangeTypesFromText(src, cuts, elRaw, nonProps)
  },
  { immediate: true }
)

watch(
  [hasSource, needRelation, needDiagram],
  ([sourceReady, relNeed, diaNeed]) => {
    if (!sourceReady) {
      activeTab.value = 'raw'
      return
    }
    if (!relNeed && activeTab.value === 'relations') activeTab.value = 'segments'
    if (!diaNeed && activeTab.value === 'diagram') activeTab.value = 'segments'
  },
  { immediate: true }
)

const segments = computed(() =>
  buildCutSegments(text.value, cutIndexes.value, rangeTypeMap.value, nonPropCodeSet.value)
)

const propSegments = computed(() => segments.value.filter((seg) => seg.isProp))

const diagramSegments = computed(() =>
  segments.value.map((seg) => ({
    id: seg.propLabel || `S${seg.index}`,
    text: seg.text,
    type: seg.elementType || '',
    proposition: seg.isProp
  }))
)

const legacyElementTokens = computed(() => {
  if (!needElement.value) return []
  return parseElementTokens(props.element).unrecognized
})

const relationTokens = computed(() => parseRelationTokens(props.relation))
const relationViews = computed(() => buildRelationObjects(props.relation))
const autoDiagrams = computed(() => buildAutoDiagram(relationViews.value, segments.value))

const statsSnapshot = computed(() => {
  const first = autoDiagrams.value[0] || {}
  return {
    cutCount: segments.value.length,
    cutPoints: cutIndexes.value.length,
    elementCount: segments.value.filter((seg) => Boolean(seg.elementType)).length,
    relationCount: relationViews.value.length,
    diagramNodeCount: Array.isArray(first.nodes) ? first.nodes.length : 0,
    diagramRelationCount: Array.isArray(first.relNodes) ? first.relNodes.length : 0
  }
})

watch(statsSnapshot, (val) => { emit('stats', val) }, { immediate: true, deep: true })

// 将每个字符及字间切分插槽打包为渲染序列，供书卷原文区事件委托使用
const charEntries = computed(() => {
  const src = text.value
  if (!src) return []
  const segList = segments.value
  const entries = []
  let segPtr = 0
  for (let i = 0; i < src.length; i++) {
    while (segPtr < segList.length && i >= segList[segPtr].end) segPtr++
    const seg = segList[segPtr]
    entries.push({
      index: i,
      ch: src[i],
      seg,
      segStart: seg && i === seg.start ? seg : null,
      isActiveSeg: Boolean(seg && selectedSegKey.value && seg.key === selectedSegKey.value),
      hasCutAfter: i < src.length - 1 && cutSet.value.has(i + 1),
      cutPos: i < src.length - 1 ? i + 1 : null
    })
  }
  return entries
})

function updateCuts(nextCuts) {
  if (props.readonly) return
  const sorted = parseCutIndexes(nextCuts, text.value.length)
  emit('update:cut', sorted.join('\n'))
  if (needElement.value && Object.keys(rangeTypeMap.value).length) {
    const nextSegments = buildCutSegments(text.value, sorted, rangeTypeMap.value, nonPropCodeSet.value)
    const formatted = formatElementLines(nextSegments)
    if (formatted || !legacyElementTokens.value.length) {
      emit('update:element', formatted)
    }
  }
}

function toggleCutAt(pos) {
  if (props.readonly || !hasSource.value) return
  const next = new Set(cutIndexes.value)
  if (next.has(pos)) next.delete(pos)
  else next.add(pos)
  updateCuts(Array.from(next))
}

function onSourceClick(event) {
  if (props.readonly || !hasSource.value) return
  const slot = event.target?.closest?.('[data-cut-pos]')
  if (slot) {
    const pos = Number(slot.getAttribute('data-cut-pos'))
    if (Number.isInteger(pos) && pos > 0 && pos < text.value.length) {
      toggleCutAt(pos)
    }
    return
  }
  const segNode = event.target?.closest?.('[data-seg-key]')
  if (segNode) {
    const key = segNode.getAttribute('data-seg-key')
    if (key) toggleSegSelection(key, false)
  }
}

async function scrollToActiveSeg() {
  if (!selectedSegKey.value) return
  await nextTick()
  const container = pdfScrollRef.value
  if (!container) return
  const target = Array.from(container.querySelectorAll('[data-seg-key]'))
    .find((el) => el.getAttribute('data-seg-key') === selectedSegKey.value)
  if (!target) return
  const cRect = container.getBoundingClientRect()
  const tRect = target.getBoundingClientRect()
  if (tRect.top < cRect.top || tRect.bottom > cRect.bottom) {
    container.scrollTo({
      top: container.scrollTop + (tRect.top - cRect.top) - container.clientHeight / 2 + tRect.height / 2,
      behavior: 'smooth'
    })
  }
}

function toggleSegSelection(segKey, shouldScroll = true) {
  selectedSegKey.value = selectedSegKey.value === segKey ? '' : segKey
  if (selectedSegKey.value && shouldScroll) {
    scrollToActiveSeg()
  }
}

function pickPropIdForHighlight(propId) {
  const hit = segments.value.find((s) => s.propLabel === propId)
  if (hit) toggleSegSelection(hit.key, true)
}

function onAutoCut() {
  if (props.readonly || !hasSource.value) return
  const cuts = autoPunctuationCuts(text.value)
  if (!cuts.length) {
    ElMessage.info('正文中未识别到可用于切分的句号或分号')
    return
  }
  updateCuts(cuts)
  ElMessage.success(`已按句号/分号生成 ${cuts.length} 个切分点`)
}

function onClearCuts() {
  if (props.readonly) return
  clearRelationPicks()
  selectedSegKey.value = ''
  updateCuts([])
}

function onSegmentTypeChange(segKey, value) {
  if (props.readonly) return
  const nextMap = { ...rangeTypeMap.value }
  if (value) nextMap[segKey] = value
  else delete nextMap[segKey]
  rangeTypeMap.value = nextMap
  const nextSegments = buildCutSegments(text.value, cutIndexes.value, nextMap, nonPropCodeSet.value)
  emit('update:element', formatElementLines(nextSegments))
}

// —— R1：关系胶囊 + 点选命题卡片配对 ——
const activeRelType = ref('S')
const pickFromProp = ref('')
const pickMultiProps = ref([])

watch(
  relationOptions,
  (opts) => {
    if (opts.length && !opts.some((item) => item.code === activeRelType.value)) {
      activeRelType.value = opts[0].code
    }
  },
  { immediate: true }
)

const isMultiMode = computed(() => isMultiRelationCode(activeRelType.value, relationOptions.value))

function clearRelationPicks() {
  pickFromProp.value = ''
  pickMultiProps.value = []
}

function selectRelType(code) {
  if (props.readonly) return
  activeRelType.value = code
  clearRelationPicks()
}

function relationLabel(item) {
  if (!item) return ''
  if (item.code === 'J' || item.code === 'I' || item.arrow === false) {
    return `${item.code} ${item.name}（多选）`
  }
  return `${item.code} ${item.name}（起点→终点）`
}

function relationWord(code) {
  const key = String(code || '').toUpperCase()
  return relationNames.value[key] || key
}

function pushRelationExpr(expr) {
  const list = relationTokens.value.slice()
  if (list.includes(expr)) {
    ElMessage.info(`关系 ${expr} 已存在`)
    return
  }
  list.push(expr)
  const joined = list.join('\n')
  emit('update:relation', joined)
  if (needDiagram.value && syncDiagramWithRelation.value) {
    emit('update:diagram', joined)
  }
}

function onRelationPoolCardClick(seg) {
  if (props.readonly || !needRelation.value) return
  if (!seg.isProp) {
    ElMessage.warning('非命题片段不参与论证关系，请选择命题卡片')
    return
  }
  if (isMultiMode.value) {
    const idx = pickMultiProps.value.indexOf(seg.propLabel)
    if (idx >= 0) pickMultiProps.value.splice(idx, 1)
    else pickMultiProps.value.push(seg.propLabel)
    return
  }
  if (!pickFromProp.value) {
    pickFromProp.value = seg.propLabel
    return
  }
  if (pickFromProp.value === seg.propLabel) {
    pickFromProp.value = ''
    return
  }
  const expr = `${activeRelType.value}(${pickFromProp.value},${seg.propLabel})`
  pickFromProp.value = ''
  pushRelationExpr(expr)
}

function confirmMultiRelation() {
  if (props.readonly) return
  if (pickMultiProps.value.length < 2) {
    ElMessage.warning('组合或同一关系请至少选中 2 张命题卡片')
    return
  }
  const expr = `${activeRelType.value}(${pickMultiProps.value.join(',')})`
  pickMultiProps.value = []
  pushRelationExpr(expr)
}

function removeRelationAt(index) {
  if (props.readonly) return
  const list = relationTokens.value.slice()
  list.splice(index, 1)
  const joined = list.join('\n')
  emit('update:relation', joined)
  if (needDiagram.value && syncDiagramWithRelation.value) {
    emit('update:diagram', joined)
  }
}

function onManualDiagramInput(val) {
  syncDiagramWithRelation.value = false
  emit('update:diagram', val)
}

function syncDiagramNow() {
  syncDiagramWithRelation.value = true
  emit('update:diagram', props.relation || '')
}
</script>

<template>
  <div class="final-layout">
    <!-- 左栏：移植自 EditableDocumentPanel 的暖纸书卷原文面板 -->
    <aside class="source-shell edit-doc-shell">
      <div class="doc-pane">
        <div class="doc-pane-head">
          <div class="doc-pane-titles">
            <div class="doc-pane-title">裁判理由原文</div>
            <div class="doc-pane-sub">
              <template v-if="hasSource">
                已设 {{ cutIndexes.length }} 个切分点 · 共 {{ segments.length }} 段；点击字间插/删切分
              </template>
              <template v-else>暂未关联带正文的裁判文书</template>
            </div>
          </div>
          <div class="doc-head-actions">
            <slot name="cut-actions" />
            <el-button
              v-if="allowAutoCut && hasSource && !readonly"
              size="small"
              type="primary"
              plain
              @click="onAutoCut"
            >
              按句号/分号预切
            </el-button>
            <el-button
              v-if="hasSource && cutIndexes.length && !readonly"
              size="small"
              plain
              type="danger"
              @click="onClearCuts"
            >
              清空
            </el-button>
          </div>
        </div>

        <div ref="pdfScrollRef" class="pdf-scroll">
          <article class="paper-sheet">
            <header class="paper-head">
              <div v-if="caseNo" class="paper-case">{{ caseNo }}</div>
              <h1 class="paper-title">{{ documentTitle || '裁判文书' }}</h1>
              <div class="paper-sub">裁判理由原文</div>
            </header>
            <div class="paper-rule"></div>

            <div v-if="hasSource" class="paper-body" @click="onSourceClick">
              <template v-for="item in charEntries" :key="item.index">
                <span
                  v-if="item.segStart"
                  class="seg-inline-badge"
                  :class="item.segStart.isProp ? 'is-prop' : 'is-nonprop'"
                >{{ item.segStart.elementType ? item.segStart.propLabel : '#' + item.segStart.index }}</span>
                <span
                  class="paper-seg-char"
                  :class="{
                    'is-active': item.isActiveSeg,
                    'has-segments': cutIndexes.length > 0
                  }"
                  :data-seg-key="item.seg ? item.seg.key : null"
                >{{ item.ch }}</span>
                <span
                  v-if="item.cutPos !== null"
                  class="cut-slot"
                  :class="{ 'has-cut': item.hasCutAfter, 'is-readonly': readonly }"
                  :data-cut-pos="readonly ? null : item.cutPos"
                  :title="readonly ? '' : (item.hasCutAfter ? `点击取消切分点 ${item.cutPos}` : `点击在位置 ${item.cutPos} 切分`)"
                />
                <span
                  v-if="item.hasCutAfter"
                  class="cut-badge"
                  :class="{ 'is-readonly': readonly }"
                  :data-cut-pos="readonly ? null : item.cutPos"
                  :title="readonly ? '' : `点击取消切分点 ${item.cutPos}`"
                >{{ item.cutPos }}</span>
              </template>
            </div>
            <div v-else class="paper-empty">
              未检测到可切分的文书正文（请先在上方选择带有正文的文书，或使用右侧「底层文本核对」手动填写）。
            </div>

            <footer class="paper-foot">— 点击字间空隙切分；点击右侧卡片可同步高亮对应段落 —</footer>
          </article>
        </div>
      </div>
    </aside>

    <!-- 右栏：移植自 FinalView 的 .final-main 分步 Tabs 工作台 -->
    <div class="final-main">
      <el-alert
        v-if="legacyElementTokens.length"
        type="info"
        :closable="false"
        show-icon
        class="mb"
        :title="`检测到自定义/旧格式要素（${legacyElementTokens.join('、')}），可在「底层文本核对」查看或直接用下拉重新标注。`"
      />

      <el-tabs v-model="activeTab" class="result-tabs">
        <el-tab-pane v-if="hasSource" label="切分与要素" name="segments">
          <div class="tab-tip">
            点击卡片可同步高亮左侧原文段落；{{ needElement ? '在卡片右侧选择对应的命题或非命题要素类型。' : '当前题型仅需完成段落切分。' }}
          </div>
          <div class="segment-list">
            <div
              v-for="seg in segments"
              :key="seg.key"
              class="segment-card"
              :class="{ active: selectedSegKey === seg.key }"
              @click="toggleSegSelection(seg.key, true)"
            >
              <div class="segment-head">
                <div class="segment-head-left">
                  <span class="seg-inline-badge" :class="seg.isProp ? 'is-prop' : 'is-nonprop'" style="margin-right:0;">
                    {{ seg.propLabel }}
                  </span>
                  <span class="segment-id">第 {{ seg.index }} 段</span>
                  <span class="segment-range">[{{ seg.start }}, {{ seg.end }}) · {{ seg.text.length }} 字</span>
                  <el-tag v-if="seg.elementType" size="small" :type="seg.isProp ? 'primary' : 'info'" effect="plain">
                    {{ seg.elementType }}
                  </el-tag>
                </div>

                <div v-if="needElement" class="seg-select-wrap" @click.stop>
                  <el-select
                    :model-value="seg.elementType"
                    size="small"
                    clearable
                    :disabled="readonly"
                    placeholder="选择要素类型"
                    style="width: 196px;"
                    @update:model-value="(val) => onSegmentTypeChange(seg.key, val || '')"
                  >
                    <el-option-group label="命题要素（可参与关系）">
                      <el-option
                        v-for="opt in propOptions"
                        :key="opt.code"
                        :label="`${opt.code} · ${opt.name}`"
                        :value="opt.code"
                      />
                    </el-option-group>
                    <el-option-group label="非命题要素">
                      <el-option
                        v-for="opt in nonPropOptions"
                        :key="opt.code"
                        :label="`${opt.code} · ${opt.name}`"
                        :value="opt.code"
                      />
                    </el-option-group>
                  </el-select>
                </div>
              </div>
              <div class="segment-text">{{ seg.text }}</div>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane v-if="hasSource && needRelation" label="关系" name="relations">
          <template v-if="!readonly">
            <div class="rel-pills">
              <button
                v-for="item in relationOptions"
                :key="item.code"
                type="button"
                class="rel-pill"
                :class="{ active: activeRelType === item.code }"
                @click="selectRelType(item.code)"
              >
                {{ relationLabel(item) }}
              </button>
            </div>

            <div class="rel-status-bar">
              <template v-if="isMultiMode">
                <span>👉 依次点击下方多张命题卡片用于 <b>{{ activeRelType }}(...)</b>（已选：{{ pickMultiProps.join('、') || '暂无' }}）</span>
                <div class="rel-multi-btns">
                  <el-button size="small" type="primary" :disabled="pickMultiProps.length < 2" @click="confirmMultiRelation">
                    确认生成
                  </el-button>
                  <el-button v-if="pickMultiProps.length" size="small" @click="clearRelationPicks">重置</el-button>
                </div>
              </template>
              <template v-else-if="pickFromProp">
                <span>✅ 已选起点 <b>{{ pickFromProp }}</b>，请再点击下方另一张卡片作为终点，自动生成 <code>{{ activeRelType }}({{ pickFromProp }}, 终点)</code></span>
                <el-button size="small" @click="clearRelationPicks">取消起点</el-button>
              </template>
              <template v-else>
                <span>👉 点击下方命题卡片先选「起点」，再点另一张命题卡片选「终点」，自动生成 <code>{{ activeRelType }}(起点, 终点)</code></span>
              </template>
            </div>

            <div v-if="!propSegments.length" class="empty-tip-box">
              当前没有可用于建立关系的命题片段（请先在「切分与要素」中确保至少切出 2 个命题段落）。
            </div>
            <div v-else class="segment-list rel-card-pool">
              <div
                v-for="seg in propSegments"
                :key="`pool-${seg.key}`"
                class="segment-card is-pool-card"
                :class="{
                  'is-from': pickFromProp === seg.propLabel,
                  'is-multi': pickMultiProps.includes(seg.propLabel)
                }"
                @click="onRelationPoolCardClick(seg)"
              >
                <div class="segment-head">
                  <div class="segment-head-left">
                    <span class="seg-inline-badge is-prop" style="margin-right:0;">{{ seg.propLabel }}</span>
                    <el-tag v-if="seg.elementType" size="small" effect="plain">{{ seg.elementType }}</el-tag>
                    <span v-if="pickFromProp === seg.propLabel" class="pick-tag from">已选起点 → 再点终点</span>
                    <span v-else-if="pickMultiProps.includes(seg.propLabel)" class="pick-tag multi">已选中组合</span>
                  </div>
                </div>
                <div class="segment-text">{{ seg.text }}</div>
              </div>
            </div>
          </template>

          <div class="section-subhead">已建立关系（{{ relationViews.length }}）</div>
          <el-empty v-if="!relationViews.length" description="暂无关系，请在上方点击命题卡片配对生成" :image-size="48" />
          <div v-else class="relation-list">
            <div v-for="(rel, idx) in relationViews" :key="rel.id" class="relation-card">
              <span class="relation-id">{{ rel.id }}</span>
              <div class="relation-expr-wrap">
                <RelationExpression
                  :relation="rel"
                  :relations="relationViews"
                  :segments="diagramSegments"
                  :word="relationWord(rel.type)"
                  :names="relationNames"
                  :type-names="segmentTypeNames"
                  @pick="pickPropIdForHighlight"
                />
              </div>
              <el-button
                v-if="!readonly"
                link
                type="danger"
                size="small"
                @click="removeRelationAt(idx)"
              >
                删除
              </el-button>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane v-if="hasSource && needDiagram" label="论证图示" name="diagram">
          <div class="tab-tip">
            论证图示会根据已切分命题和关系自动排版生成（支持缩放与查看命题索引）。
          </div>
          <ArgumentDiagram
            v-if="autoDiagrams.length"
            :diagrams="autoDiagrams"
            :segments="diagramSegments"
            :rules="normalizedGuide.diagramRules"
            readonly
          />
          <el-empty v-else description="请先在「切分与要素」和「关系」页完成标注，论证图示将自动生成" :image-size="56" />
        </el-tab-pane>

        <el-tab-pane v-if="showRawTab || !hasSource" label="底层文本核对" name="raw">
          <div class="tab-tip">
            这里展示实时同步给后端判分器的标准文本格式，可直接核对或在特殊情况下手动微调。
          </div>
          <div class="raw-editor-grid">
            <div class="raw-field">
              <div class="raw-label">切分（每行一个切分点下标）</div>
              <el-input
                :model-value="cut"
                type="textarea"
                :rows="3"
                :disabled="readonly"
                placeholder="每行一个切分点，如：10"
                @update:model-value="(val) => emit('update:cut', val)"
              />
            </div>
            <div v-if="needElement" class="raw-field">
              <div class="raw-label">要素（如 P1:SF）</div>
              <el-input
                :model-value="element"
                type="textarea"
                :rows="3"
                :disabled="readonly"
                placeholder="每行一个要素，如：P1:SF"
                @update:model-value="(val) => emit('update:element', val)"
              />
            </div>
            <div v-if="needRelation" class="raw-field">
              <div class="raw-label">关系（如 S(P1,P2)）</div>
              <el-input
                :model-value="relation"
                type="textarea"
                :rows="3"
                :disabled="readonly"
                placeholder="每行一个关系，如：S(P1,P2)"
                @update:model-value="(val) => emit('update:relation', val)"
              />
            </div>
            <div v-if="needDiagram" class="raw-field">
              <div class="raw-label-row">
                <span class="raw-label">图示结构（默认与关系同步）</span>
                <el-button
                  v-if="!readonly && !syncDiagramWithRelation"
                  link
                  type="primary"
                  size="small"
                  @click="syncDiagramNow"
                >
                  恢复与关系同步
                </el-button>
              </div>
              <el-input
                :model-value="diagram"
                type="textarea"
                :rows="3"
                :disabled="readonly"
                placeholder="每行一个图示结构，如：S(P1,P2)"
                @update:model-value="onManualDiagramInput"
              />
            </div>
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<style scoped>
.mb { margin-bottom: 12px; }
.final-layout {
  display: flex;
  gap: 12px;
  align-items: flex-start;
  min-width: 0;
  width: 100%;
}
/* 左栏：完全复刻 EditableDocumentPanel 的暖纸书卷样式与固定停靠高度 */
.edit-doc-shell {
  width: clamp(320px, 40%, 500px);
  flex: 0 0 auto;
  min-width: 0;
  min-height: 0;
  box-sizing: border-box;
  position: sticky;
  top: 8px;
  height: calc(100vh - 280px);
  min-height: 440px;
}
.doc-pane {
  width: 100%;
  height: 100%;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fff;
  overflow: hidden;
}
.doc-pane-head {
  flex: none;
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px 12px;
  border-bottom: 1px solid var(--line);
  background: #fffdf9;
}
.doc-pane-titles { min-width: 0; }
.doc-pane-title { font-weight: 600; font-size: 14px; color: var(--ink); }
.doc-pane-sub { font-size: 12px; color: var(--faint); margin-top: 2px; line-height: 1.5; }
.doc-head-actions { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.doc-head-actions .el-button + .el-button { margin-left: 0; }

.pdf-scroll {
  flex: 1;
  min-height: 0;
  overflow: auto;
  overscroll-behavior: contain;
  padding: 14px;
  background: linear-gradient(180deg, #eae4d8 0%, #f1ece2 100%);
}
.paper-sheet {
  max-width: 720px;
  margin: 0 auto;
  min-height: 100%;
  box-sizing: border-box;
  background: #fffefa;
  border: 1px solid #e7e0d2;
  border-radius: 4px;
  box-shadow: 0 10px 28px rgba(45, 36, 22, 0.13);
  padding: 24px clamp(18px, 2.8vw, 32px) 20px;
  display: flex;
  flex-direction: column;
}
.paper-head { text-align: center; }
.paper-case { font-size: 12px; letter-spacing: .14em; color: #7b7468; margin-bottom: 6px; }
.paper-title {
  margin: 0 0 6px;
  font-family: var(--font-display);
  font-size: 20px;
  font-weight: 600;
  line-height: 1.45;
  color: #171512;
  letter-spacing: .02em;
}
.paper-sub { font-size: 12px; color: #8a8378; letter-spacing: .12em; }
.paper-rule { height: 1px; margin: 14px 0 18px; background: linear-gradient(90deg, transparent, #c9bfad, transparent); }
.paper-body {
  font-family: "Songti SC", "STSong", "SimSun", "Noto Serif SC", serif;
  font-size: 16px;
  line-height: 2.1;
  color: #1f1c18;
  white-space: pre-wrap;
  word-break: break-word;
  text-align: justify;
  user-select: none;
}
.paper-seg-char {
  padding: 1px 0;
  border-radius: 3px;
  transition: background .12s ease;
}
.paper-seg-char.has-segments {
  background: rgba(214, 178, 120, 0.18);
  cursor: pointer;
}
.paper-seg-char.is-active {
  background: #e4b97f;
}
.seg-inline-badge {
  display: inline-flex;
  align-items: center;
  padding: 0 5px;
  height: 17px;
  border-radius: 4px;
  font-family: var(--font-sans, sans-serif);
  font-size: 11px;
  font-weight: 700;
  margin-right: 3px;
  color: #ffffff;
  vertical-align: 1px;
}
.seg-inline-badge.is-prop { background: #2563eb; }
.seg-inline-badge.is-nonprop { background: #6b7280; }

.cut-slot {
  display: inline-block;
  width: 4px;
  height: 18px;
  vertical-align: -3px;
  margin: 0 -1px;
  border-radius: 2px;
  cursor: pointer;
  transition: background .12s ease;
}
.cut-slot:not(.is-readonly):hover { background: rgba(37, 99, 235, 0.55); }
.cut-slot.has-cut { width: 3px; height: 20px; margin: 0 3px; background: #dc2626; }
.cut-slot.is-readonly { cursor: default; }
.cut-badge {
  position: relative;
  top: -10px;
  font-family: Consolas, Monaco, monospace;
  font-size: 10px;
  font-weight: 700;
  color: #b91c1c;
  background: #fee2e2;
  padding: 0 3px;
  border-radius: 3px;
  margin-right: 2px;
  cursor: pointer;
}
.cut-badge.is-readonly { cursor: default; }
.paper-empty { color: var(--faint); font-size: 13px; line-height: 1.7; padding: 12px 0; }
.paper-foot { margin-top: auto; padding-top: 22px; text-align: center; font-size: 11.5px; color: #a29a8d; letter-spacing: .12em; }

/* 右栏：移植自 FinalView .final-main */
.final-main {
  flex: 1;
  min-width: 0;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 10px;
  padding: 8px 16px 14px;
}
.tab-tip {
  font-size: 12px;
  color: var(--muted);
  background: #faf8f3;
  border: 1px solid var(--line);
  border-radius: 6px;
  padding: 7px 10px;
  margin-bottom: 10px;
}
.segment-list { display: flex; flex-direction: column; gap: 8px; }
.segment-card {
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 10px 12px;
  cursor: pointer;
  transition: border-color .15s ease, background .15s ease, box-shadow .15s ease;
  background: #fff;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.segment-card:hover { border-color: var(--line-strong); background: #fdfbf7; }
.segment-card.active { border-color: var(--accent); background: #faf5ea; }
.segment-card.is-from { border-color: #2563eb; background: #eff6ff; box-shadow: 0 0 0 2px rgba(37, 99, 235, 0.14); }
.segment-card.is-multi { border-color: #7c3aed; background: #f5f3ff; box-shadow: 0 0 0 2px rgba(124, 58, 237, 0.14); }
.segment-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.segment-head-left { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.segment-id { font-weight: 700; color: var(--ink); font-size: 13px; }
.segment-range { font-size: 11px; color: var(--faint); font-family: Consolas, monospace; }
.segment-text { font-size: 13.5px; line-height: 1.75; color: var(--ink); white-space: pre-wrap; word-break: break-word; }

/* 显式高对比关系胶囊 */
.rel-pills { display: flex; flex-wrap: wrap; gap: 8px; margin-bottom: 10px; }
.rel-pill {
  appearance: none;
  border: 1px solid #cfc5b3;
  background: #ffffff;
  color: #1f1d1a;
  padding: 6px 12px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: all .12s ease;
}
.rel-pill:hover { background: #faf8f3; color: #1f1d1a; border-color: #1f1d1a; }
.rel-pill.active { background: #1f1d1a; color: #ffffff; border-color: #1f1d1a; }

.rel-status-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  color: #1e40af;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  border-radius: 8px;
  padding: 8px 12px;
  margin-bottom: 10px;
}
.rel-multi-btns { display: flex; align-items: center; gap: 6px; }
.rel-card-pool { max-height: 240px; overflow-y: auto; padding-right: 2px; }
.pick-tag {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 4px;
  color: #fff;
}
.pick-tag.from { background: #2563eb; }
.pick-tag.multi { background: #7c3aed; }
.empty-tip-box {
  font-size: 12px;
  color: var(--muted);
  background: #faf8f3;
  border: 1px dashed var(--line-strong);
  border-radius: 8px;
  padding: 12px;
}
.section-subhead { font-size: 13px; font-weight: 700; color: var(--ink-2); margin: 14px 0 8px; }
.relation-list { display: flex; flex-direction: column; gap: 8px; }
.relation-card {
  display: flex;
  align-items: center;
  gap: 10px;
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 10px 12px;
  min-width: 0;
  background: #fff;
}
.relation-id { flex: none; font-size: 12px; color: var(--faint); font-family: Consolas, Monaco, monospace; }
.relation-expr-wrap { flex: 1; min-width: 0; }

.raw-editor-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: 10px;
}
.raw-field { display: flex; flex-direction: column; gap: 4px; }
.raw-label-row { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
.raw-label { font-size: 12px; color: var(--muted); font-weight: 600; }

@media (max-width: 960px) {
  .final-layout { flex-direction: column; }
  .edit-doc-shell {
    width: 100%;
    position: relative;
    top: auto;
    height: 380px;
    min-height: 260px;
  }
  .final-main { width: 100%; box-sizing: border-box; }
}
</style>
