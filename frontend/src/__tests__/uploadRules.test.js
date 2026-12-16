import { describe, it, expect } from 'vitest'
import {
  DOCUMENT_EXTENSIONS,
  DOCUMENT_UNSUPPORTED,
  deriveDocumentTitleFromFileName,
  validateUploadFile
} from '@/utils/uploadRules'

describe('uploadRules', () => {
  it('derives readable document title from file name', () => {
    expect(deriveDocumentTitleFromFileName('real-judgment.txt')).toBe('real-judgment')
    expect(deriveDocumentTitleFromFileName('C:\\docs\\买卖合同纠纷.docx')).toBe('买卖合同纠纷')
    expect(deriveDocumentTitleFromFileName('v1.2.案件材料.pdf')).toBe('v1.2.案件材料')
    expect(deriveDocumentTitleFromFileName('无扩展名文书')).toBe('无扩展名文书')
    expect(deriveDocumentTitleFromFileName('.txt')).toBe('.txt')
    expect(deriveDocumentTitleFromFileName('')).toBe('')
  })

  it('validates document extension and empty content', () => {
    expect(validateUploadFile({ name: 'case.txt', size: 10 }, DOCUMENT_EXTENSIONS, DOCUMENT_UNSUPPORTED)).toBe('')
    expect(validateUploadFile({ name: 'case.exe', size: 10 }, DOCUMENT_EXTENSIONS, DOCUMENT_UNSUPPORTED)).toBe(DOCUMENT_UNSUPPORTED)
    expect(validateUploadFile({ name: 'case.txt', size: 0 }, DOCUMENT_EXTENSIONS, DOCUMENT_UNSUPPORTED)).toBe('文件内容为空')
  })
})
