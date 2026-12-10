// 浏览器端最小 ZIP 读取器：支持 stored(0) 与 deflate(8) 两种压缩方式。
// 用于 Mock 模式下解析真实导出的 ZIP 包与 XLSX 文件，避免依赖第三方库。

const ZIP_EOCD_SIG = 0x06054b50
const ZIP_CENTRAL_SIG = 0x02014b50
const ZIP_LOCAL_SIG = 0x04034b50
const ZIP64_EOCD_SIG = 0x06064b50

const textDecoder = new TextDecoder('utf-8')

function toBytes(input) {
  if (input instanceof Uint8Array) return input
  if (input instanceof ArrayBuffer) return new Uint8Array(input)
  if (input && typeof input.buffer === 'object' && input.buffer instanceof ArrayBuffer) {
    return new Uint8Array(input.buffer, input.byteOffset || 0, input.byteLength || input.length)
  }
  return null
}

async function inflateRaw(bytes) {
  if (typeof DecompressionStream === 'undefined') {
    throw new Error('当前浏览器不支持解压 ZIP 文件')
  }
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw'))
  const buffer = await new Response(stream).arrayBuffer()
  return new Uint8Array(buffer)
}

function findEndOfCentralDirectory(view, length) {
  const min = Math.max(0, length - 22 - 0xffff)
  for (let offset = length - 22; offset >= min; offset -= 1) {
    if (view.getUint32(offset, true) === ZIP_EOCD_SIG) return offset
  }
  return -1
}

/**
 * 读取 ZIP 全部文件。
 * @param {ArrayBuffer | Uint8Array | Blob | File} input
 * @returns {Promise<Map<string, Uint8Array>>}
 */
export async function readZipEntries(input) {
  let raw = input
  if (raw && typeof raw.arrayBuffer === 'function') raw = await raw.arrayBuffer()
  const bytes = toBytes(raw)
  if (!bytes || bytes.length < 22) {
    throw new Error('ZIP 文件为空或已损坏')
  }
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  const eocd = findEndOfCentralDirectory(view, bytes.length)
  if (eocd < 0) {
    if (view.getUint32(bytes.length - 20, true) === ZIP64_EOCD_SIG) {
      throw new Error('暂不支持 ZIP64 格式的压缩包')
    }
    throw new Error('ZIP 文件为空或已损坏')
  }
  const entryCount = view.getUint16(eocd + 10, true)
  const centralSize = view.getUint32(eocd + 12, true)
  const centralOffset = view.getUint32(eocd + 16, true)
  if (centralOffset + centralSize > bytes.length + 2) {
    throw new Error('ZIP 文件为空或已损坏')
  }

  const entries = new Map()
  let cursor = centralOffset
  for (let index = 0; index < entryCount; index += 1) {
    if (cursor + 46 > bytes.length) throw new Error('ZIP 文件为空或已损坏')
    if (view.getUint32(cursor, true) !== ZIP_CENTRAL_SIG) {
      throw new Error('ZIP 文件为空或已损坏')
    }
    const method = view.getUint16(cursor + 10, true)
    const compressedSize = view.getUint32(cursor + 20, true)
    const uncompressedSize = view.getUint32(cursor + 24, true)
    const nameLength = view.getUint16(cursor + 28, true)
    const extraLength = view.getUint16(cursor + 30, true)
    const commentLength = view.getUint16(cursor + 32, true)
    const localOffset = view.getUint32(cursor + 42, true)
    const nameStart = cursor + 46
    const name = textDecoder.decode(bytes.subarray(nameStart, nameStart + nameLength))
    cursor = nameStart + nameLength + extraLength + commentLength

    if (name.endsWith('/')) continue
    if (localOffset + 30 > bytes.length) throw new Error('ZIP 文件为空或已损坏')
    if (view.getUint32(localOffset, true) !== ZIP_LOCAL_SIG) {
      throw new Error('ZIP 文件为空或已损坏')
    }
    const localNameLength = view.getUint16(localOffset + 26, true)
    const localExtraLength = view.getUint16(localOffset + 28, true)
    const dataStart = localOffset + 30 + localNameLength + localExtraLength
    const dataEnd = dataStart + compressedSize
    if (dataEnd > bytes.length) throw new Error('ZIP 文件为空或已损坏')
    const compressed = bytes.subarray(dataStart, dataEnd)

    let content
    if (method === 0) {
      content = compressed.slice()
    } else if (method === 8) {
      content = await inflateRaw(compressed)
    } else {
      throw new Error('ZIP 使用了不支持的压缩方式：' + method)
    }
    if (uncompressedSize && content.length !== uncompressedSize) {
      // 部分打包器在数据描述符中写入大小，这里只做容量保护，不因不一致直接失败。
      if (content.length === 0) throw new Error('ZIP 文件解压失败')
    }
    entries.set(name, content)
  }
  return entries
}

export function bytesToText(bytes) {
  if (!bytes) return ''
  return textDecoder.decode(bytes)
}

/**
 * 按名字取文件文本：兼容带目录前缀与大小写差异的条目。
 */
export function textEntry(entries, name) {
  const exact = entries.get(name)
  if (exact) return bytesToText(exact)
  const lower = name.toLowerCase()
  for (const [key, value] of entries.entries()) {
    const normalized = key.toLowerCase()
    if (normalized === lower || normalized.endsWith('/' + lower)) {
      return bytesToText(value)
    }
  }
  return null
}
