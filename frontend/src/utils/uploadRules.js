// 上传文件的扩展名白名单与前端校验，需与后端 FileUploadValidator 保持一致。

export const DOCUMENT_EXTENSIONS = ['doc', 'docx', 'pdf', 'txt', 'md', 'csv']
export const MATERIAL_EXTENSIONS = ['doc', 'docx', 'pdf', 'txt', 'md', 'zip', 'png', 'jpg', 'jpeg', 'svg']

export const DOCUMENT_ACCEPT = '.doc,.docx,.pdf,.txt,.md,.csv'
export const MATERIAL_ACCEPT = '.doc,.docx,.pdf,.txt,.md,.zip,.png,.jpg,.jpeg,.svg'

export const DOCUMENT_UNSUPPORTED = '仅支持 Word / PDF / 纯文本文件'
export const MATERIAL_UNSUPPORTED = '不支持该文件格式，仅支持 doc/docx/pdf/txt/md/zip/png/jpg/jpeg/svg'
export const EMPTY_CONTENT = '文件内容为空'

export function extensionOf(fileName) {
  if (!fileName) return ''
  const name = String(fileName).replace(/\\/g, '/')
  const base = name.slice(name.lastIndexOf('/') + 1)
  const dot = base.lastIndexOf('.')
  return dot >= 0 && dot < base.length - 1 ? base.slice(dot + 1).toLowerCase() : ''
}

/**
 * 校验待上传文件（空文件 / 扩展名白名单）。
 * @returns {string} 错误提示，合法时返回空字符串
 */
export function validateUploadFile(file, extensions, message = MATERIAL_UNSUPPORTED) {
  if (!file) return '请选择要上传的文件'
  if (file.size === 0) return EMPTY_CONTENT
  const ext = extensionOf(file.name)
  if (!ext || !extensions.includes(ext)) return message
  return ''
}
