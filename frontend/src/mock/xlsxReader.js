// 浏览器端最小 XLSX 读取器：解析 xl/sharedStrings.xml 与第一个 worksheet。
// 只负责“读取单元格文本”，表头映射与业务校验交给调用方。

import { readZipEntries, textEntry } from './zipReader'

function parseXml(text) {
  if (typeof DOMParser === 'undefined') {
    throw new Error('当前环境不支持解析 Excel 文件')
  }
  const doc = new DOMParser().parseFromString(text, 'application/xml')
  if (doc.getElementsByTagName('parsererror').length) {
    throw new Error('Excel 文件内容格式错误')
  }
  return doc
}

function textOf(element) {
  if (!element) return ''
  return Array.from(element.getElementsByTagName('t'))
    .map((node) => node.textContent || '')
    .join('')
}

function columnIndex(ref) {
  const letters = String(ref || '').replace(/[^A-Za-z]/g, '').toUpperCase()
  if (!letters) return -1
  let index = 0
  for (const ch of letters) {
    index = index * 26 + (ch.charCodeAt(0) - 64)
  }
  return index - 1
}

function sharedStrings(doc) {
  if (!doc) return []
  return Array.from(doc.getElementsByTagName('si')).map((item) => {
    const direct = Array.from(item.getElementsByTagName('t'))
    if (direct.length) return direct.map((node) => node.textContent || '').join('')
    return textOf(item)
  })
}

function firstWorksheet(entries) {
  const direct = textEntry(entries, 'xl/worksheets/sheet1.xml')
  if (direct != null) return direct
  const keys = Array.from(entries.keys())
    .filter((key) => /^xl\/worksheets\/sheet\d+\.xml$/i.test(key))
    .sort((a, b) => {
      const na = Number((a.match(/sheet(\d+)\.xml$/i) || [])[1] || 0)
      const nb = Number((b.match(/sheet(\d+)\.xml$/i) || [])[1] || 0)
      return na - nb
    })
  if (!keys.length) return null
  const key = keys[0]
  return textEntry(entries, key)
}

/**
 * 读取 XLSX 第一张工作表。
 * @returns {Promise<Array<{ rowNumber: number, cells: string[] }>>}
 */
export async function readXlsxRows(input) {
  const entries = await readZipEntries(input)
  const sheetText = firstWorksheet(entries)
  if (!sheetText) {
    throw new Error('Excel 文件缺少工作表，请下载模板重新填写')
  }
  const sharedText = textEntry(entries, 'xl/sharedStrings.xml')
  const shared = sharedText ? sharedStrings(parseXml(sharedText)) : []
  const sheet = parseXml(sheetText)
  const rows = []
  const rowNodes = Array.from(sheet.getElementsByTagName('row'))
  rowNodes.forEach((rowNode, rowIndex) => {
    const rowNumber = Number(rowNode.getAttribute('r')) || rowIndex + 1
    const cells = []
    const cellNodes = Array.from(rowNode.getElementsByTagName('c'))
    for (const cell of cellNodes) {
      const col = columnIndex(cell.getAttribute('r'))
      const index = col >= 0 ? col : cells.length
      const type = cell.getAttribute('t')
      let value = ''
      if (type === 'inlineStr') {
        const inline = cell.getElementsByTagName('is')[0]
        value = inline ? textOf(inline) : ''
      } else {
        const v = cell.getElementsByTagName('v')[0]
        const raw = v ? (v.textContent || '') : ''
        if (type === 's') {
          const sharedIndex = Number(raw)
          value = Number.isInteger(sharedIndex) ? (shared[sharedIndex] || '') : ''
        } else {
          value = raw
        }
      }
      cells[index] = String(value == null ? '' : value)
    }
    for (let i = 0; i < cells.length; i += 1) {
      if (cells[i] == null) cells[i] = ''
    }
    rows.push({ rowNumber, cells })
  })
  return rows
}
