// 纯 JS 标准 ZIP（Stored / UTF-8）打包工具，用于 Mock 模式生成可正常解压的真实 .zip 文件

const CRC_TABLE = (() => {
  const table = new Uint32Array(256)
  for (let i = 0; i < 256; i++) {
    let c = i
    for (let k = 0; k < 8; k++) {
      c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1)
    }
    table[i] = c >>> 0
  }
  return table
})()

function crc32(bytes) {
  let c = 0xffffffff
  for (let i = 0; i < bytes.length; i++) {
    c = CRC_TABLE[(c ^ bytes[i]) & 0xff] ^ (c >>> 8)
  }
  return (c ^ 0xffffffff) >>> 0
}

/**
 * @param {Array<{ name: string, content: string | Uint8Array }>} files
 * @returns {Blob}
 */
export function buildZipBlob(files) {
  const encoder = new TextEncoder()
  const localParts = []
  const centralParts = []
  let offset = 0

  for (const file of files) {
    const nameBytes = encoder.encode(file.name)
    const dataBytes = typeof file.content === 'string' ? encoder.encode(file.content) : file.content
    const crc = crc32(dataBytes)
    const size = dataBytes.length

    // Local File Header (30 bytes + filename)
    const localHeader = new ArrayBuffer(30 + nameBytes.length)
    const lv = new DataView(localHeader)
    lv.setUint32(0, 0x04034b50, true) // signature
    lv.setUint16(4, 20, true)         // version needed
    lv.setUint16(6, 0x0800, true)     // UTF-8 flag
    lv.setUint16(8, 0, true)          // compression: 0 = store
    lv.setUint16(10, 0, true)         // mod time
    lv.setUint16(12, 0x5821, true)    // mod date
    lv.setUint32(14, crc, true)
    lv.setUint32(18, size, true)
    lv.setUint32(22, size, true)
    lv.setUint16(26, nameBytes.length, true)
    lv.setUint16(28, 0, true)
    new Uint8Array(localHeader, 30).set(nameBytes)

    localParts.push(new Uint8Array(localHeader), dataBytes)

    // Central Directory Header (46 bytes + filename)
    const centralHeader = new ArrayBuffer(46 + nameBytes.length)
    const cv = new DataView(centralHeader)
    cv.setUint32(0, 0x02014b50, true) // signature
    cv.setUint16(4, 20, true)         // version made by
    cv.setUint16(6, 20, true)         // version needed
    cv.setUint16(8, 0x0800, true)     // UTF-8 flag
    cv.setUint16(10, 0, true)         // compression: store
    cv.setUint16(12, 0, true)         // mod time
    cv.setUint16(14, 0x5821, true)    // mod date
    cv.setUint32(16, crc, true)
    cv.setUint32(20, size, true)
    cv.setUint32(24, size, true)
    cv.setUint16(28, nameBytes.length, true)
    cv.setUint16(30, 0, true)
    cv.setUint16(32, 0, true)
    cv.setUint16(34, 0, true)
    cv.setUint16(36, 0, true)
    cv.setUint32(38, 0, true)
    cv.setUint32(42, offset, true)
    new Uint8Array(centralHeader, 46).set(nameBytes)

    centralParts.push(new Uint8Array(centralHeader))
    offset += 30 + nameBytes.length + size
  }

  let centralSize = 0
  for (const part of centralParts) centralSize += part.length

  // End of Central Directory Record (22 bytes)
  const eocd = new ArrayBuffer(22)
  const ev = new DataView(eocd)
  ev.setUint32(0, 0x06054b50, true)
  ev.setUint16(4, 0, true)
  ev.setUint16(6, 0, true)
  ev.setUint16(8, files.length, true)
  ev.setUint16(10, files.length, true)
  ev.setUint32(12, centralSize, true)
  ev.setUint32(16, offset, true)
  ev.setUint16(20, 0, true)

  return new Blob([...localParts, ...centralParts, new Uint8Array(eocd)], { type: 'application/zip' })
}
