// 数值与显示格式化

export function percent(v) {
  if (v == null || v === '' || Number.isNaN(Number(v))) return '—'
  return (Number(v)).toFixed(1) + '%'
}

function pad(n) {
  return String(n).padStart(2, '0')
}

// 统一显示为 YYYY-MM-DD HH:mm；兼容后端 LocalDateTime 序列化出的 ISO 字符串
// （2026-09-12T10:00:00 / 2026-09-12T10:00:00.000Z）、时间戳以及已经格式化过的文本。
export function fmtDateTime(s) {
  if (s == null || s === '') return ''
  if (typeof s === 'number' || s instanceof Date) {
    const d = s instanceof Date ? s : new Date(s)
    if (Number.isNaN(d.getTime())) return String(s)
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
  }
  const text = String(s).trim()
  const matched = text.match(/^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})/)
  if (matched) {
    return `${matched[1]}-${matched[2]}-${matched[3]} ${matched[4]}:${matched[5]}`
  }
  const d = new Date(text)
  if (!Number.isNaN(d.getTime())) {
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
  }
  return text
}

// 统一显示为 YYYY-MM-DD HH:mm:ss；用于需要精确到秒的填写时间等字段，
// 兼容后端 LocalDateTime 序列化出的 ISO 字符串（含小数秒）。
export function fmtDateTimeSeconds(s) {
  if (s == null || s === '') return ''
  if (typeof s === 'number' || s instanceof Date) {
    const d = s instanceof Date ? s : new Date(s)
    if (Number.isNaN(d.getTime())) return String(s)
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
  }
  const text = String(s).trim()
  const matched = text.match(/^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?/)
  if (matched) {
    return `${matched[1]}-${matched[2]}-${matched[3]} ${matched[4]}:${matched[5]}:${matched[6] || '00'}`
  }
  const d = new Date(text)
  if (!Number.isNaN(d.getTime())) {
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
  }
  return text
}

// 差异度 = 1 − 一致度；一致度 = 2 × 相同项数 / (甲项数 + 乙项数)
export function computeAgreement(aCount, bCount, sameCount) {
  if (aCount + bCount === 0) return { agreement: null, difference: null, note: '无数据' }
  const agreement = (2 * sameCount) / (aCount + bCount)
  return {
    agreement: agreement * 100,
    difference: (1 - agreement) * 100,
    note: ''
  }
}
